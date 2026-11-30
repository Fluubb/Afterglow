package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A pack's own images, from `image.NAME = <sampler> <pixelFormat> <internalFormat> <pixelType> <clear> <relative>
 * <sizes>` lines of shaders.properties, in Iris's form. A relative image is two scale factors of the screen; any
 * other is two sizes (2D) or three (3D). The sampler name is `none` for an image read only as an image.
 * buffers are the pack's storage buffers, `bufferObject.N = SIZE` in bytes, bound after the images in the same set.
 */
public record ImageDirectives(List<Image> images, List<Buffer> buffers, Map<String, Map<String, Integer>> stageSamplers,
                              Map<Integer, byte[]> uploads) {
    public static final ImageDirectives NONE = new ImageDirectives(List.of(), List.of());

    public ImageDirectives(List<Image> images, List<Buffer> buffers) {
        this(images, buffers, Map.of(), Map.of());
    }

    /**
     * These images and the pack's raw 3D textures, each one more image: not cleared, filled once made from uploads (by
     * image index), and sampled under the pack's sampler name in the programs of its stage only (stageSamplers: stage,
     * then sampler, then image index; the stage "*" is every stage). Two lines naming the same file and format share
     * an image.
     */
    public ImageDirectives withRawTextures(List<PackTextures.RawTexture> raw) {
        if (raw.isEmpty()) {
            return this;
        }
        List<Image> all = new ArrayList<>(images);
        Map<String, Map<String, Integer>> samplers = new LinkedHashMap<>();
        Map<Integer, byte[]> data = new LinkedHashMap<>();
        Map<String, Integer> byFile = new HashMap<>();
        for (PackTextures.RawTexture texture : raw) {
            String file = texture.path() + " " + texture.format();
            Integer index = byFile.get(file);
            if (index == null) {
                index = all.size();
                String name = "afterglow_raw" + index;
                all.add(new Image(index, name, name + "_sampler", texture.format(), false, false, 3, texture.width(),
                    texture.height(), texture.depth(), 1f, 1f));
                byFile.put(file, index);
                data.put(index, texture.data());
            }
            samplers.computeIfAbsent(texture.stage() == null ? "*" : texture.stage(), k -> new LinkedHashMap<>())
                .put(texture.sampler(), index);
        }
        return new ImageDirectives(List.copyOf(all), buffers, Map.copyOf(samplers), Map.copyOf(data));
    }

    private static final Pattern OPAQUE_DECLARATION = Pattern.compile(
        "(?:layout\\s*\\(([^)]*)\\)\\s*)?uniform\\s+((?:\\w+\\s+)*?)([ui]?)(image2D|image3D|sampler3D)\\s+(\\w+(?:\\s*,\\s*\\w+)*)\\s*;");

    /**
     * These images and a placeholder for each 3D sampler the programs declare that the pack does not make here
     * (Solas's floodfillSampler, whose image lines sit under a macro its GLSL defines): one voxel, cleared each frame,
     * so it reads as zero, as an unbound one does on Iris. Images (Shrimple's imgLocalBlockMask) get none; see below. A colour buffer written as an image (colorimgN, shadowcolorimgN) is not given one: what a
     * program writes there must reach the buffer, which Afterglow cannot do yet. sources are the programs' texts after
     * preprocessing; warnings receives a line for each placeholder.
     */
    public ImageDirectives withPlaceholders(List<String> sources, List<String> warnings) {
        Map<String, Binding> known = bindings();
        Set<String> rawSamplers = new HashSet<>();
        stageSamplers.values().forEach(m -> rawSamplers.addAll(m.keySet()));
        List<Image> all = new ArrayList<>(images);
        Set<String> placed = new HashSet<>();
        for (String source : sources) {
            List<GlslLexer.Token> tokens = new ArrayList<>(GlslLexer.lex(source));
            GlslRewriter.resolveSamplerNameMacros(tokens);
            StringBuilder text = new StringBuilder();
            for (GlslLexer.Token t : tokens) {
                if (t.kind() != GlslLexer.Kind.COMMENT && t.kind() != GlslLexer.Kind.DIRECTIVE) {
                    text.append(t.text());
                }
            }
            Matcher m = OPAQUE_DECLARATION.matcher(text);
            while (m.find()) {
              for (String name : m.group(5).split("\\s*,\\s*")) {
                if (known.containsKey(name) || rawSamplers.contains(name) || placed.contains(name)
                        || name.matches("(shadow)?colorimg\\d+") || SamplerNames.resolve(name) != SamplerNames.UNSUPPORTED) {
                    continue;
                }
                boolean image = m.group(4).startsWith("image");
                // The game's device has no robust image access: a placeholder read or written past its one texel
                // (imageLoad, imageStore, texelFetch, or a function given the sampler) is undefined, and may fault the
                // GPU. Only a sampler read with texture() and its kin, whose addressing keeps it in bounds, gets one.
                if (image || !onlySampled(name, sources)) {
                    continue;
                }
                ImageFormat format = null;
                if (image && m.group(1) != null) {
                    for (String part : m.group(1).split(",")) {
                        format = format != null ? format : ImageFormat.byName(part.strip()).orElse(null);
                    }
                } else if (!image) {
                    format = m.group(3).equals("u") ? ImageFormat.R32UI : m.group(3).equals("i") ? ImageFormat.R32I
                        : ImageFormat.RGBA8;
                }
                if (format == null) {
                    continue;
                }
                boolean three = m.group(4).endsWith("3D");
                int index = all.size();
                String storage = image ? name : "afterglow_placeholder" + index;
                all.add(new Image(index, storage, image ? null : name, format, true, false, three ? 3 : 2, 1, 1, 1, 1f, 1f));
                placed.add(name);
                warnings.add((image ? "image " : "sampler ") + name + " is declared but the pack makes no image for it here;"
                    + " it reads as zero");
              }
            }
        }
        if (placed.isEmpty()) {
            return this;
        }
        return new ImageDirectives(List.copyOf(all), buffers, stageSamplers, uploads);
    }

    private static final Pattern SAMPLING_CALL = Pattern.compile("^(texture|texture3D|textureLod|texture3DLod|textureGrad)$");

    /** True when every use of name in every source, past its declarations, is the first argument of a sampling call. */
    private static boolean onlySampled(String name, List<String> sources) {
        for (String source : sources) {
            String uncommented = source.replaceAll("/\\*(?s:.*?)\\*/|//[^\\n]*", " ");
            // The name, and any macro naming it (Shrimple: #define TEX_CLOUDS texClouds), outside directives.
            Set<String> spellings = new HashSet<>(Set.of(name));
            Matcher alias = Pattern.compile("(?m)^\\s*#\\s*define\\s+(\\w+)\\s+" + Pattern.quote(name) + "\\s*$").matcher(uncommented);
            while (alias.find()) {
                spellings.add(alias.group(1));
            }
            String code = uncommented.replaceAll("(?m)^\\s*#.*$", " ");
            for (String spelling : spellings) {
            Pattern declared = Pattern.compile("uniform\\s+(?:\\w+\\s+)*[ui]?sampler3D\\s+(?:\\w+\\s*,\\s*)*"
                + Pattern.quote(spelling) + "\\b");
            String text = declared.matcher(code).replaceAll(" ");
            Matcher m = Pattern.compile("\\b" + Pattern.quote(spelling) + "\\b").matcher(text);
            while (m.find()) {
                // What comes before the name: "texture(" (possibly with spaces) is a sampling call.
                String before = text.substring(Math.max(0, m.start() - 64), m.start());
                Matcher call = Pattern.compile("(\\w+)\\s*\\(\\s*$").matcher(before);
                if (!call.find() || !SAMPLING_CALL.matcher(call.group(1)).matches()) {
                    return false;
                }
            }
            }
        }
        return true;
    }

    /**
     * bindings(), with the raw 3D textures of this stage's programs (gbuffers, deferred, composite, prepare, begin)
     * under the names the pack samples them by.
     */
    public Map<String, Binding> bindings(String stage) {
        Map<String, Binding> bindings = bindings();
        if (stageSamplers.isEmpty()) {
            return bindings;
        }
        Map<String, Binding> withRaw = new LinkedHashMap<>(bindings);
        for (String key : List.of("*", stage)) {
            stageSamplers.getOrDefault(key, Map.of()).forEach((sampler, index) -> {
                int binding = 2 * index + 1;
                withRaw.put(sampler, new Binding(binding, false, "layout(set = " + SET + ", binding = " + binding + ")"));
            });
        }
        return withRaw;
    }
    /** The descriptor set the images are bound in, in every program and in compute programs. */
    public static final int SET = 1;
    /** What a storage buffer is called among the bindings: the pack's binding number follows it. */
    public static final String BUFFER_PREFIX = "bufferObject.";
    /** How many storage buffers a pack may have, as in Iris: bufferObject.0 to bufferObject.15. */
    public static final int MAX_BUFFERS = 16;

    /**
     * A storage buffer: index is the binding the pack declares it at, size its bytes; a relative one
     * (`bufferObject.N = SIZE true SCALE_X SCALE_Y`, as in Iris) has size bytes for each pixel of the screen scaled by
     * scaleX and scaleY, and is made anew, zeroed, when the screen's size changes.
     */
    public record Buffer(int index, long size, boolean relative, float scaleX, float scaleY) {
        public Buffer(int index, long size) {
            this(index, size, false, 1f, 1f);
        }

        /** Its bytes for a screen of this size. */
        public long bytes(int screenWidth, int screenHeight) {
            if (!relative) {
                return size;
            }
            return size * Math.max(1, (long) Math.ceil(screenWidth * scaleX)) * Math.max(1, (long) Math.ceil(screenHeight * scaleY));
        }
    }

    /** sampler is null when the pack named none. depth is 1 for a 2D image. index is the image's place in the list. */
    public record Image(int index, String name, String sampler, ImageFormat format, boolean clear, boolean relative,
                        int dimensions, int width, int height, int depth, float scaleX, float scaleY) {
        /** Width, height and depth for a screen of this size. A relative image is at least one texel each way. */
        public int[] size(int screenWidth, int screenHeight) {
            if (!relative) {
                return new int[] {width, height, depth};
            }
            return new int[] {Math.max(1, (int) Math.ceil(screenWidth * scaleX)),
                Math.max(1, (int) Math.ceil(screenHeight * scaleY)), 1};
        }

        public long bytes(int screenWidth, int screenHeight) {
            int[] s = size(screenWidth, screenHeight);
            return (long) s[0] * s[1] * s[2] * format.bytes();
        }
    }

    /** Where a name is bound in set 1: storage is true for the image itself, false for its sampler. */
    public record Binding(int binding, boolean storage, String layout) {}

    private static final Pattern IMAGE = Pattern.compile("^image\\.([A-Za-z_]\\w*)\\s*=\\s*(.*)$");
    private static final Pattern BUFFER = Pattern.compile("^bufferObject\\.(\\d+)\\s*=\\s*(.*)$");

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static ImageDirectives parse(String properties) throws PackException {
        return parse(properties, Map.of());
    }

    /** As above; a size may be a macro, as Iris expands them in shaders.properties (COLORED_LIGHTING 64 COLORED_LIGHTING). */
    public static ImageDirectives parse(String properties, Map<String, String> macros) throws PackException {
        List<Image> images = new ArrayList<>();
        Set<String> names = new HashSet<>();
        List<Buffer> buffers = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            Matcher b = BUFFER.matcher(line);
            if (b.matches()) {
                Buffer buffer = parseBuffer(b.group(1), b.group(2).strip().split("\\s+"), macros, i + 1);
                // As for any key of shaders.properties in Iris, a later line replaces an earlier one (Shrimple sets
                // bufferObject.5=0, then a relative bufferObject.5); a size of 0 is no buffer.
                buffers.removeIf(other -> other.index() == Integer.parseInt(b.group(1)));
                if (buffer != null) {
                    buffers.add(buffer);
                }
                continue;
            }
            Matcher m = IMAGE.matcher(line);
            if (!m.matches()) {
                continue;
            }
            String[] tokens = m.group(2).strip().split("\\s+");
            for (int t = 6; t < tokens.length; t++) {
                String value = macros.get(tokens[t]);
                if (value != null && !value.isBlank()) {
                    tokens[t] = value.strip();
                }
            }
            Image image = parseImage(images.size(), m.group(1), tokens, i + 1);
            if (!names.add(image.name()) || (image.sampler() != null && !names.add(image.sampler()))) {
                throw fail(i + 1, "image." + image.name() + " uses a name another image already has");
            }
            images.add(image);
        }
        return new ImageDirectives(List.copyOf(images), List.copyOf(buffers));
    }

    private static Buffer parseBuffer(String number, String[] t, Map<String, String> macros, int line) throws PackException {
        String name = BUFFER_PREFIX + number;
        int index;
        try {
            index = Integer.parseInt(number);
        } catch (NumberFormatException e) {
            throw fail(line, name + " is not a buffer number");
        }
        if (index >= MAX_BUFFERS) {
            throw fail(line, name + ": a pack has bufferObject.0 to bufferObject." + (MAX_BUFFERS - 1));
        }
        boolean relative = false;
        float scaleX = 1f;
        float scaleY = 1f;
        if (t.length == 4) {
            relative = bool(t[1], line, name);
            try {
                scaleX = Float.parseFloat(macros.getOrDefault(t[2], t[2]).strip());
                scaleY = Float.parseFloat(macros.getOrDefault(t[3], t[3]).strip());
            } catch (NumberFormatException e) {
                throw fail(line, name + " has a scale that is not a number");
            }
            if (relative && (scaleX <= 0f || scaleY <= 0f)) {
                throw fail(line, name + " has a scale that is not above zero");
            }
        } else if (t.length != 1) {
            throw fail(line, name + " needs a size, or a size, relative and two scales");
        }
        String value = macros.getOrDefault(t[0], t[0]).strip();
        long size;
        try {
            size = Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw fail(line, name + " has a size that is not a number");
        }
        if (size < 0) {
            throw fail(line, name + " has a size below zero");
        }
        return size == 0 ? null : new Buffer(index, size, relative, scaleX, scaleY);
    }

    private static Image parseImage(int index, String name, String[] t, int line) throws PackException {
        if (t.length < 8) {
            throw fail(line, "image." + name + " needs a sampler, two formats, a pixel type, clear, relative and its size");
        }
        String sampler = t[0].equals("none") ? null : t[0];
        ImageFormat format = ImageFormat.byName(t[2]).orElseThrow(() -> fail(line, "image." + name + " has the format "
            + t[2] + ", which an image cannot have (three-component formats have no image form)"));
        boolean clear = bool(t[4], line, "image." + name);
        boolean relative = bool(t[5], line, "image." + name);
        int sizes = t.length - 6;
        try {
            if (relative) {
                if (sizes != 2) {
                    throw fail(line, "relative image." + name + " needs two scale factors");
                }
                float sx = Float.parseFloat(t[6]);
                float sy = Float.parseFloat(t[7]);
                if (!(sx > 0) || !(sy > 0)) {
                    throw fail(line, "image." + name + " has a scale that is not above zero");
                }
                return new Image(index, name, sampler, format, clear, true, 2, 0, 0, 1, sx, sy);
            }
            if (sizes != 2 && sizes != 3) {
                throw fail(line, "image." + name + " needs two sizes (2D) or three (3D); 1D images are not supported");
            }
            int w = Integer.parseInt(t[6]);
            int h = Integer.parseInt(t[7]);
            int d = sizes == 3 ? Integer.parseInt(t[8]) : 1;
            if (w <= 0 || h <= 0 || d <= 0) {
                throw fail(line, "image." + name + " has a size that is not above zero");
            }
            return new Image(index, name, sampler, format, clear, false, sizes, w, h, d, 0f, 0f);
        } catch (NumberFormatException e) {
            throw fail(line, "image." + name + " has a size that is not a number");
        }
    }

    private static boolean bool(String value, int line, String name) throws PackException {
        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw fail(line, name + ": '" + value + "' is not true or false");
        };
    }

    private static PackException fail(int line, String message) {
        return new PackException(message, "shaders/shaders.properties", line);
    }

    /**
     * Why these images and buffers cannot be made on a device with these limits, or empty. budget is the memory the images may
     * take in all: Afterglow allows three quarters of the device's largest local heap.
     */
    public Optional<String> tooLarge(int screenWidth, int screenHeight, int max2d, int max3d, long maxBufferRange,
                                     long budget) {
        long total = 0;
        for (Image image : images) {
            int[] s = image.size(screenWidth, screenHeight);
            int max = image.dimensions() == 3 ? max3d : max2d;
            if (s[0] > max || s[1] > max || (image.dimensions() == 3 && s[2] > max)) {
                return Optional.of("image " + image.name() + " is " + sizeText(image, s) + ", larger than the "
                    + max + " a side this graphics card allows");
            }
            total += image.bytes(screenWidth, screenHeight);
        }
        for (Buffer buffer : buffers) {
            long bytes = buffer.bytes(screenWidth, screenHeight);
            if (bytes > maxBufferRange) {
                return Optional.of(BUFFER_PREFIX + buffer.index() + " is " + (bytes >> 20) + " MiB, larger than the "
                    + (maxBufferRange >> 20) + " MiB a storage buffer may have on this graphics card");
            }
            total += bytes;
        }
        if (total > budget) {
            return Optional.of("the pack's images and buffers need " + (total >> 20) + " MiB, more than the " + (budget >> 20)
                + " MiB Afterglow lets them have on this graphics card");
        }
        return Optional.empty();
    }

    private static String sizeText(Image image, int[] s) {
        return s[0] + "x" + s[1] + (image.dimensions() == 3 ? "x" + s[2] : "") + " " + image.format().glsl();
    }

    /** Every image and image sampler by name, with its binding in set 1 and the layout qualifier that declares it. */
    public Map<String, Binding> bindings() {
        Map<String, Binding> bindings = new LinkedHashMap<>();
        for (Image image : images) {
            int storage = 2 * image.index();
            bindings.put(image.name(), new Binding(storage, true,
                "layout(set = " + SET + ", binding = " + storage + ", " + image.format().glsl() + ")"));
            if (image.sampler() != null) {
                bindings.put(image.sampler(), new Binding(storage + 1, false,
                    "layout(set = " + SET + ", binding = " + (storage + 1) + ")"));
            }
        }
        for (Buffer buffer : buffers) {
            int binding = 2 * images.size() + buffer.index();
            bindings.put(BUFFER_PREFIX + buffer.index(), new Binding(binding, true,
                "layout(std430, set = " + SET + ", binding = " + binding + ")"));
        }
        return bindings;
    }
}
