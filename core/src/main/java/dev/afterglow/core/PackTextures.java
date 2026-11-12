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
                           List<String> warnings) {
    public record Texture(String path, byte[] png) {}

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
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String where = "shaders.properties:" + (i + 1) + ": ";
            String key = m.group(2);
            boolean isCustom = m.group(1).equals("customTexture");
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
        return new PackTextures(noise, Map.copyOf(frozen), Map.copyOf(custom), List.copyOf(warnings));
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
