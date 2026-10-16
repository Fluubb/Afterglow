package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The work a pack asks Afterglow to do natively, from afterglow.pass.* lines of shaders.properties (after its
 * conditionals): afterglow.pass.taau=true, afterglow.pass.taau.scale (a number or an option macro: 0.5 0.67 0.75 1.0),
 * afterglow.pass.taau.sharpness (0 to 1). Other loaders ignore these keys.
 */
public record NativePasses(boolean taau, double scale, double sharpness, List<String> warnings) {
    public static final NativePasses NONE = new NativePasses(false, 1.0, 0.25, List.of());
    private static final Set<Double> SCALES = Set.of(0.5, 0.67, 0.75, 1.0);

    public static NativePasses parse(String properties, Map<String, String> macros) {
        boolean taau = false;
        String scaleText = null;
        String sharpnessText = null;
        for (String raw : properties.replace("\r\n", "\n").split("\n")) {
            String line = raw.strip();
            int eq = line.indexOf('=');
            if (eq <= 0 || !line.startsWith("afterglow.pass.")) {
                continue;
            }
            String key = line.substring(0, eq).strip();
            String value = line.substring(eq + 1).strip();
            switch (key) {
                case "afterglow.pass.taau" -> taau = value.equals("true");
                case "afterglow.pass.taau.scale" -> scaleText = value;
                case "afterglow.pass.taau.sharpness" -> sharpnessText = value;
                default -> { }
            }
        }
        if (!taau) {
            return NONE;
        }
        List<String> warnings = new ArrayList<>();
        double scale = 1.0;
        if (scaleText != null) {
            Double read = number(scaleText, macros);
            if (read == null || !SCALES.contains(read)) {
                warnings.add("afterglow.pass.taau.scale " + scaleText + " is not one of 0.5 0.67 0.75 1.0; the level is drawn at full size");
            } else {
                scale = read;
            }
        }
        double sharpness = NONE.sharpness();
        if (sharpnessText != null) {
            Double read = number(sharpnessText, macros);
            if (read == null) {
                warnings.add("afterglow.pass.taau.sharpness " + sharpnessText + " is not a number; it is " + sharpness);
            } else {
                sharpness = Math.max(0.0, Math.min(1.0, read));
            }
        }
        return new NativePasses(true, scale, sharpness, List.copyOf(warnings));
    }

    private static Double number(String text, Map<String, String> macros) {
        String value = macros.getOrDefault(text, text);
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
