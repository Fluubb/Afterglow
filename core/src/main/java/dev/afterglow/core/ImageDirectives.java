package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A pack's own images, from `image.NAME = <sampler> <pixelFormat> <internalFormat> <pixelType> <clear> <relative>
 * <sizes>` lines of shaders.properties, in Iris's form. A relative image is two scale factors of the screen; any
 * other is two sizes (2D) or three (3D). The sampler name is `none` for an image read only as an image.
 * storageBuffers is true when the pack also asks for `bufferObject.N`, which Afterglow does not provide.
 */
public record ImageDirectives(List<Image> images, boolean storageBuffers) {
    public static final ImageDirectives NONE = new ImageDirectives(List.of(), false);
    /** The descriptor set the images are bound in, in every program and in compute programs. */
    public static final int SET = 1;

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
    private static final Pattern BUFFER = Pattern.compile("^bufferObject\\.\\d+\\s*=.*$");

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static ImageDirectives parse(String properties) throws PackException {
        return parse(properties, Map.of());
    }

    /** As above; a size may be a macro, as Iris expands them in shaders.properties (COLORED_LIGHTING 64 COLORED_LIGHTING). */
    public static ImageDirectives parse(String properties, Map<String, String> macros) throws PackException {
        List<Image> images = new ArrayList<>();
        Set<String> names = new HashSet<>();
        boolean buffers = false;
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (BUFFER.matcher(line).matches()) {
                buffers = true;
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
        return new ImageDirectives(List.copyOf(images), buffers);
    }

    private static Image parseImage(int index, String name, String[] t, int line) throws PackException {
        if (t.length < 8) {
            throw fail(line, "image." + name + " needs a sampler, two formats, a pixel type, clear, relative and its size");
        }
        String sampler = t[0].equals("none") ? null : t[0];
        ImageFormat format = ImageFormat.byName(t[2]).orElseThrow(() -> fail(line, "image." + name + " has the format "
            + t[2] + ", which an image cannot have (three-component formats have no image form)"));
        boolean clear = bool(t[4], line, name);
        boolean relative = bool(t[5], line, name);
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
            default -> throw fail(line, "image." + name + ": '" + value + "' is not true or false");
        };
    }

    private static PackException fail(int line, String message) {
        return new PackException(message, "shaders/shaders.properties", line);
    }

    /**
     * Why these images cannot be made on a device with these limits, or empty. budget is the memory the images may
     * take in all: Afterglow allows three quarters of the device's largest local heap.
     */
    public Optional<String> tooLarge(int screenWidth, int screenHeight, int max2d, int max3d, long budget) {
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
        if (total > budget) {
            return Optional.of("the pack's images need " + (total >> 20) + " MiB, more than the " + (budget >> 20)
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
        return bindings;
    }
}
