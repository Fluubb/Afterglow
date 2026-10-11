package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How shaders.properties asks a geometry program's fragments to be blended and alpha-tested.
 * Nothing declared for a program means the game's own state stays.
 */
public record GeometryStates(Map<String, Blend> programBlend, Map<String, Map<Integer, Blend>> bufferBlend,
                             Map<String, AlphaTest> alphaTest, List<String> warnings) {
    /** Factor names are those of the game's BlendFactor constants, which are OpenGL's without the prefix. */
    public record Blend(boolean off, String srcColor, String dstColor, String srcAlpha, String dstAlpha) {
        public static final Blend OFF = new Blend(true, "ONE", "ZERO", "ONE", "ZERO");
    }

    /** Fragments whose alpha is not greater than greaterThan are discarded; off means no alpha test at all. */
    public record AlphaTest(boolean off, float greaterThan) {
        public static final AlphaTest OFF = new AlphaTest(true, 0f);
    }

    public static final GeometryStates NONE = new GeometryStates(Map.of(), Map.of(), Map.of(), List.of());

    private static final Set<String> FACTORS = Set.of("ZERO", "ONE", "SRC_COLOR", "ONE_MINUS_SRC_COLOR", "DST_COLOR",
        "ONE_MINUS_DST_COLOR", "SRC_ALPHA", "ONE_MINUS_SRC_ALPHA", "DST_ALPHA", "ONE_MINUS_DST_ALPHA", "SRC_ALPHA_SATURATE");
    private static final Pattern BLEND = Pattern.compile("^blend\\.(\\w+)(?:\\.(\\w+))?\\s*=\\s*(.*)$");
    private static final Pattern ALPHA = Pattern.compile("^alphaTest\\.(\\w+)\\s*=\\s*(.*)$");

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static GeometryStates parse(String properties) {
        Map<String, Blend> programBlend = new HashMap<>();
        Map<String, Map<Integer, Blend>> bufferBlend = new HashMap<>();
        Map<String, AlphaTest> alphaTest = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            String where = "shaders.properties:" + (i + 1) + ": ";
            Matcher blend = BLEND.matcher(line);
            if (blend.matches()) {
                String program = blend.group(1);
                Blend value = blendOf(blend.group(3).strip());
                if (value == null) {
                    warnings.add(where + "blend '" + blend.group(3).strip() + "' is not 'off' or four blend factors; ignored");
                } else if (blend.group(2) == null) {
                    programBlend.put(program, value);
                } else {
                    int buffer = colourBuffer(program, blend.group(2));
                    if (buffer < 0) {
                        warnings.add(where + blend.group(2) + " is not a colour buffer " + program + " can blend into; ignored");
                    } else {
                        bufferBlend.computeIfAbsent(program, k -> new HashMap<>()).put(buffer, value);
                    }
                }
                continue;
            }
            Matcher alpha = ALPHA.matcher(line);
            if (alpha.matches()) {
                String value = alpha.group(2).strip();
                String[] parts = value.split("\\s+");
                if (value.equals("off")) {
                    alphaTest.put(alpha.group(1), AlphaTest.OFF);
                } else if (parts.length == 2 && parts[0].equals("GREATER") && isNumber(parts[1])) {
                    alphaTest.put(alpha.group(1), new AlphaTest(false, Float.parseFloat(parts[1])));
                } else {
                    warnings.add(where + "alphaTest '" + value + "' is not 'off' or 'GREATER <number>'; ignored");
                }
            }
        }
        Map<String, Map<Integer, Blend>> frozen = new HashMap<>();
        bufferBlend.forEach((program, buffers) -> frozen.put(program, Map.copyOf(buffers)));
        return new GeometryStates(Map.copyOf(programBlend), Map.copyOf(frozen), Map.copyOf(alphaTest), List.copyOf(warnings));
    }

    public Optional<Blend> blendFor(String program, int buffer) {
        Blend own = bufferBlend.getOrDefault(program, Map.of()).get(buffer);
        return Optional.ofNullable(own != null ? own : programBlend.get(program));
    }

    public Optional<AlphaTest> alphaTestFor(String program) {
        return Optional.ofNullable(alphaTest.get(program));
    }

    private static Blend blendOf(String value) {
        if (value.equals("off")) {
            return Blend.OFF;
        }
        String[] parts = value.split("\\s+");
        if (parts.length != 4) {
            return null;
        }
        for (String part : parts) {
            if (!FACTORS.contains(part)) {
                return null;
            }
        }
        return new Blend(false, parts[0], parts[1], parts[2], parts[3]);
    }

    /** The shadow program's buffers are the shadow colour targets; every other program's are colour buffers 0 to 7. */
    private static int colourBuffer(String program, String name) {
        int slot = SamplerNames.resolve(name);
        if (program.equals("shadow")) {
            return slot == SamplerNames.SHADOW_COLOR0 ? 0 : slot == SamplerNames.SHADOW_COLOR1 ? 1 : -1;
        }
        return slot >= 0 ? slot : -1;
    }

    private static boolean isNumber(String text) {
        try {
            Float.parseFloat(text);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
