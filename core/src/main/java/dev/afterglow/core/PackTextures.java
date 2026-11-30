package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The textures a pack supplies through shaders.properties: its noise texture, and textures that stand in for a
 * colour buffer while one stage's programs read it. Core holds the PNG bytes; decoding is the mod's job.
 */
public record PackTextures(Texture noise, Map<String, Map<Integer, Texture>> byStage, Map<String, CustomTexture> custom,
                           List<String> warnings, List<RawTexture> raw) {
    public record Texture(String path, byte[] png) {}

    /**
     * A raw 3D texture, `texture.STAGE.SAMPLER = path TEXTURE_3D FORMAT W H D PIXEL_FORMAT PIXEL_TYPE` (Photon,
     * Mellow, Kappa, Bloop): the file's texels, widened to format when the file has three channels. stage is null for
     * a customTexture line (every stage). On Vulkan it becomes one of the pack's images (ImageDirectives.withRawTextures).
     */
    public record RawTexture(String stage, String sampler, String path, ImageFormat format, int width, int height,
                             int depth, byte[] data) {}

    public PackTextures(Texture noise, Map<String, Map<Integer, Texture>> byStage, Map<String, CustomTexture> custom,
                        List<String> warnings) {
        this(noise, byStage, custom, warnings, List.of());
    }

    /**
     * A customTexture.NAME line: a texture bound under NAME in every program. png is a file of the pack, or
     * gameLocation a texture the game has loaded (minecraft:textures/atlas/blocks.png is the block atlas); one is null.
     */
    public record CustomTexture(String name, Texture png, String gameLocation) {}

    public static final PackTextures NONE = new PackTextures(null, Map.of(), Map.of(), List.of());

    private static final Pattern GAME_LOCATION = Pattern.compile("^[a-z0-9_.-]+:[a-z0-9_./-]+$");

    private static final Pattern LINE = Pattern.compile("^(texture|customTexture)\\.([\\w.]+)\\s*=\\s*(.*)$");
    private static final Set<String> STAGES = Set.of("gbuffers", "deferred", "composite", "prepare", "begin");
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static PackTextures parse(String properties, PackFiles files) throws IOException {
        Texture noise = null;
        Map<String, Map<Integer, Texture>> byStage = new HashMap<>();
        Map<String, CustomTexture> custom = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        List<RawTexture> raw = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String where = "shaders.properties:" + (i + 1) + ": ";
            String key = m.group(2);
            boolean isCustom = m.group(1).equals("customTexture");
            String[] parts = m.group(3).strip().split("\\s+");
            if (parts.length > 1 && parts[1].equals("TEXTURE_3D")) {
                readRaw(where, key, isCustom, parts, files, raw, warnings);
                continue;
            }
            if (isCustom) {
                String value = m.group(3).strip();
                if (value.split("\\s+").length > 1) {
                    warnings.add(where + "customTexture." + key + ": raw textures and textures with parameters are not supported yet");
                    continue;
                }
                if (GAME_LOCATION.matcher(value).matches()) {
                    custom.put(key, new CustomTexture(key, null, value));
                    continue;
                }
            }
            String stage = null;
            int buffer = -1;
            if (!isCustom && !key.equals("noise")) {
                int dot = key.indexOf('.');
                stage = dot < 0 ? key : key.substring(0, dot);
                String name = dot < 0 ? "" : key.substring(dot + 1);
                if (!STAGES.contains(stage)) {
                    warnings.add(where + "textures for the " + stage + " stage are not supported yet");
                    continue;
                }
                buffer = SamplerNames.resolve(name);
                if (buffer < 0) {
                    warnings.add(where + name + " is not a colour buffer a texture can replace");
                    continue;
                }
            }
            String value = m.group(3).strip();
            if (value.isEmpty() || value.split("\\s+").length > 1) {
                warnings.add(where + "raw textures and textures with parameters are not supported yet");
                continue;
            }
            Optional<String> path = insideShaders(value);
            if (path.isEmpty()) {
                warnings.add(where + "texture path leaves the shaders folder: " + value);
                continue;
            }
            Optional<byte[]> bytes = files.readBytes(path.get());
            if (bytes.isEmpty()) {
                warnings.add(where + "texture file not found: " + path.get());
                continue;
            }
            if (!isPng(bytes.get())) {
                warnings.add(where + path.get() + " is not a PNG file");
                continue;
            }
            Texture texture = new Texture(path.get(), bytes.get());
            if (isCustom) {
                custom.put(key, new CustomTexture(key, texture, null));
            } else if (stage == null) {
                noise = texture;
            } else {
                byStage.computeIfAbsent(stage, k -> new HashMap<>()).put(buffer, texture);
            }
        }
        Map<String, Map<Integer, Texture>> frozen = new HashMap<>();
        byStage.forEach((stage, textures) -> frozen.put(stage, Map.copyOf(textures)));
        return new PackTextures(noise, Map.copyOf(frozen), Map.copyOf(custom), List.copyOf(warnings), List.copyOf(raw));
    }

    /** The texture formats a raw 3D texture may have, by the internal format named, and its channels' bytes. */
    private static final Map<String, ImageFormat> RAW_FORMATS = Map.ofEntries(
        Map.entry("R8", ImageFormat.R8), Map.entry("RG8", ImageFormat.RG8), Map.entry("RGB8", ImageFormat.RGBA8),
        Map.entry("RGBA8", ImageFormat.RGBA8), Map.entry("R16F", ImageFormat.R16F), Map.entry("RG16F", ImageFormat.RG16F),
        Map.entry("RGB16F", ImageFormat.RGBA16F), Map.entry("RGBA16F", ImageFormat.RGBA16F),
        Map.entry("R32F", ImageFormat.R32F), Map.entry("RG32F", ImageFormat.RG32F), Map.entry("RGB32F", ImageFormat.RGBA32F),
        Map.entry("RGBA32F", ImageFormat.RGBA32F));
    private static final Map<String, Integer> PIXEL_CHANNELS = Map.of("RED", 1, "RG", 2, "RGB", 3, "RGBA", 4);
    private static final Map<String, Integer> PIXEL_BYTES = Map.of("UNSIGNED_BYTE", 1, "HALF_FLOAT", 2, "FLOAT", 4);

    private static void readRaw(String where, String key, boolean isCustom, String[] parts, PackFiles files,
                                List<RawTexture> raw, List<String> warnings) throws IOException {
        String stage = null;
        String sampler = key;
        if (!isCustom) {
            int dot = key.indexOf('.');
            stage = dot < 0 ? key : key.substring(0, dot);
            sampler = dot < 0 ? "" : key.substring(dot + 1);
            if (!STAGES.contains(stage)) {
                warnings.add(where + "textures for the " + stage + " stage are not supported yet");
                return;
            }
        }
        // Photon writes texture.deferred.colortex6.1; read as colortex6 (what the number means to Iris is not checked).
        sampler = sampler.replaceFirst("\\.\\d+$", "");
        if (!sampler.matches("[A-Za-z_]\\w*")) {
            warnings.add(where + "'" + sampler + "' is not a sampler name");
            return;
        }
        if (parts.length != 8) {
            warnings.add(where + "a TEXTURE_3D line needs a path, TEXTURE_3D, a format, three sizes, a pixel format and a type");
            return;
        }
        ImageFormat format = RAW_FORMATS.get(parts[2]);
        Integer channels = PIXEL_CHANNELS.get(parts[6]);
        Integer bytes = PIXEL_BYTES.get(parts[7]);
        int formatChannels = format == null ? 0 : parts[2].startsWith("RGBA") || parts[2].startsWith("RGB")
            ? (parts[2].startsWith("RGBA") ? 4 : 3) : parts[2].startsWith("RG") ? 2 : 1;
        int componentBytes = format == null ? 0 : parts[2].endsWith("32F") ? 4 : parts[2].endsWith("16F") ? 2 : 1;
        if (format == null || channels == null || bytes == null || channels != formatChannels || bytes != componentBytes) {
            warnings.add(where + "raw texture format " + parts[2] + " " + parts[6] + " " + parts[7] + " is not supported yet");
            return;
        }
        int width;
        int height;
        int depth;
        try {
            width = Integer.parseInt(parts[3]);
            height = Integer.parseInt(parts[4]);
            depth = Integer.parseInt(parts[5]);
        } catch (NumberFormatException e) {
            warnings.add(where + "a raw texture's sizes are not whole numbers");
            return;
        }
        if (width <= 0 || height <= 0 || depth <= 0) {
            warnings.add(where + "a raw texture's sizes must be above zero");
            return;
        }
        Optional<String> path = insideShaders(parts[0]);
        if (path.isEmpty()) {
            warnings.add(where + "texture path leaves the shaders folder: " + parts[0]);
            return;
        }
        Optional<byte[]> file = files.readBytes(path.get());
        if (file.isEmpty()) {
            warnings.add(where + "texture file not found: " + path.get());
            return;
        }
        long texels = (long) width * height * depth;
        if (file.get().length != texels * channels * bytes) {
            warnings.add(where + path.get() + " has " + file.get().length + " bytes, not the " + texels * channels * bytes
                + " its line describes");
            return;
        }
        raw.add(new RawTexture(stage, sampler, path.get(), format, width, height, depth,
            widened(file.get(), texels, channels, bytes)));
    }

    /** Three channels become four, alpha one: images have no three-channel formats. Others are left as they are. */
    static byte[] widened(byte[] data, long texels, int channels, int bytes) {
        if (channels != 3) {
            return data;
        }
        byte[] out = new byte[(int) (texels * 4 * bytes)];
        // One in the component's own encoding, little-endian as the file is: 0xFF, half 0x3C00, float 0x3F800000.
        byte[] one = bytes == 1 ? new byte[] {(byte) 0xFF} : bytes == 2 ? new byte[] {0x00, 0x3C}
            : new byte[] {0x00, 0x00, (byte) 0x80, 0x3F};
        for (long t = 0; t < texels; t++) {
            System.arraycopy(data, (int) (t * 3 * bytes), out, (int) (t * 4 * bytes), 3 * bytes);
            System.arraycopy(one, 0, out, (int) (t * 4 * bytes + 3 * bytes), bytes);
        }
        return out;
    }

    /** The textures that replace colour buffers for one stage's programs, by buffer index. */
    public Map<Integer, Texture> forStage(String stage) {
        return byStage.getOrDefault(stage, Map.of());
    }

    /** value relative to shaders/, normalised; nothing when it would leave that folder. */
    private static Optional<String> insideShaders(String value) {
        Deque<String> parts = new ArrayDeque<>();
        for (String part : value.replace('\\', '/').split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    return Optional.empty();
                }
                parts.removeLast();
            } else {
                parts.addLast(part);
            }
        }
        return parts.isEmpty() ? Optional.empty() : Optional.of("shaders/" + String.join("/", parts));
    }

    private static boolean isPng(byte[] bytes) {
        if (bytes.length < PNG_SIGNATURE.length) {
            return false;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (bytes[i] != PNG_SIGNATURE[i]) {
                return false;
            }
        }
        return true;
    }
}
