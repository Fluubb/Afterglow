package dev.afterglow.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The constants a pack declares to configure its shadow pass, read from its sources after preprocessing.
 * distanceRenderMul is -1 when the pack does not set it.
 */
public record ShadowSettings(int resolution, float distance, float sunPathRotation, float intervalSize,
                             float distanceRenderMul, boolean hardwareFiltering,
                             BufferFormat color0Format, BufferFormat color1Format) {
    public static final ShadowSettings DEFAULT =
        new ShadowSettings(1024, 160f, 0f, 2f, -1f, false, BufferFormat.RGBA8_UNORM, BufferFormat.RGBA8_UNORM);

    /** The largest shadow map Afterglow draws. */
    public static final int MAX_RESOLUTION = 8192;

    private static final Pattern CONSTANT = Pattern.compile(
        "const\\s+(?:int|float|bool)\\s+(shadowMapResolution|shadowDistance|sunPathRotation|shadowIntervalSize"
            + "|shadowDistanceRenderMul|shadowHardwareFiltering|shadowcolor0Format|shadowcolor1Format)\\s*=\\s*([^;]*);");
    private static final Pattern NUMBER = Pattern.compile("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?[fF]?");

    /** How far from the camera terrain is drawn into the shadow map. */
    public float renderDistance() {
        return distanceRenderMul > 0f ? distance * distanceRenderMul : distance;
    }

    /** sources are preprocessed program texts, the most authoritative first: its value for a constant wins. */
    public static ShadowSettings parse(List<String> sources, List<String> warnings) throws PackException {
        Map<String, String> values = new LinkedHashMap<>();
        for (String source : sources) {
            // Sources keep their comments, and packs leave old declarations commented out. Buffer formats are the
            // exception: they are not GLSL constants, so packs declare them inside block comments.
            String withoutLineComments = source.replaceAll("//[^\\n]*", "");
            collect(withoutLineComments.replaceAll("(?s)/\\*.*?\\*/", " "), false, values, warnings);
            collect(withoutLineComments, true, values, warnings);
        }
        int resolution = DEFAULT.resolution;
        String declared = values.get("shadowMapResolution");
        if (declared != null && number(declared, "shadowMapResolution", warnings).isPresent()) {
            float value = number(declared, "shadowMapResolution", warnings).get();
            resolution = (int) value;
            if (value != resolution || resolution <= 0) {
                throw new PackException("shadowMapResolution " + declared + " is not a whole number from 1 to 8192", null, 0);
            }
            if (resolution > MAX_RESOLUTION) {
                // A pack's "unplayable" preset (I Like Vanilla: 12288) is drawn at the largest map, not refused.
                warnings.add("shadowMapResolution " + declared + " is more than " + MAX_RESOLUTION + "; using " + MAX_RESOLUTION);
                resolution = MAX_RESOLUTION;
            }
        }
        return new ShadowSettings(resolution,
            floatOf(values, "shadowDistance", DEFAULT.distance, warnings),
            floatOf(values, "sunPathRotation", DEFAULT.sunPathRotation, warnings),
            floatOf(values, "shadowIntervalSize", DEFAULT.intervalSize, warnings),
            floatOf(values, "shadowDistanceRenderMul", DEFAULT.distanceRenderMul, warnings),
            "true".equals(values.get("shadowHardwareFiltering")),
            format(values, "shadowcolor0Format"), format(values, "shadowcolor1Format"));
    }

    /** Records the first value of each constant in text: the buffer formats, or everything but them. */
    private static void collect(String text, boolean formats, Map<String, String> values, List<String> warnings) {
        Matcher m = CONSTANT.matcher(text);
        while (m.find()) {
            String name = m.group(1);
            if (name.endsWith("Format") != formats) {
                continue;
            }
            String value = m.group(2).strip();
            String first = values.putIfAbsent(name, value);
            if (first != null && !first.equals(value)) {
                String warning = name + " is declared as " + first + " and as " + value + "; using " + first;
                if (!warnings.contains(warning)) {
                    warnings.add(warning);
                }
            }
        }
    }

    private static float floatOf(Map<String, String> values, String name, float fallback, List<String> warnings) {
        String declared = values.get(name);
        return declared == null ? fallback : number(declared, name, warnings).orElse(fallback);
    }

    private static Optional<Float> number(String text, String name, List<String> warnings) {
        if (!NUMBER.matcher(text).matches()) {
            String warning = name + " = " + text + " is not a number Afterglow can read; using the default";
            if (!warnings.contains(warning)) {
                warnings.add(warning);
            }
            return Optional.empty();
        }
        return Optional.of(Float.parseFloat(text.replaceAll("[fF]$", "")));
    }

    private static BufferFormat format(Map<String, String> values, String name) throws PackException {
        String declared = values.get(name);
        if (declared == null) {
            return BufferFormat.RGBA8_UNORM;
        }
        return BufferFormat.byLegacyName(declared)
            .orElseThrow(() -> new PackException("unknown buffer format " + declared + " for " + name, null, 0));
    }
}
