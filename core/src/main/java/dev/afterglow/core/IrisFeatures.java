package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Iris features a pack asks for in shaders.properties. Each feature Afterglow has is a macro,
 * IRIS_FEATURE_<NAME>, among the standard macros: packs test it in their sources and in shaders.properties.
 */
public record IrisFeatures(List<String> required, List<String> optional) {
    public static final String PREFIX = "IRIS_FEATURE_";
    public static final String CUSTOM_IMAGES = PREFIX + "CUSTOM_IMAGES";

    private static final Pattern LINE = Pattern.compile("^iris\\.features\\.(required|optional)\\s*=\\s*(.*)$");

    public static IrisFeatures parse(String properties) {
        List<String> required = new ArrayList<>();
        List<String> optional = new ArrayList<>();
        for (String line : properties.replace("\r\n", "\n").split("\n")) {
            Matcher m = LINE.matcher(line.strip());
            if (!m.matches()) {
                continue;
            }
            for (String name : m.group(2).strip().split("\\s+")) {
                if (!name.isEmpty()) {
                    (m.group(1).equals("required") ? required : optional).add(name.toUpperCase(Locale.ROOT));
                }
            }
        }
        return new IrisFeatures(List.copyOf(required), List.copyOf(optional));
    }

    /** The required features with no macro among these. */
    public List<String> missing(Set<String> macroNames) {
        return required.stream().filter(f -> !macroNames.contains(PREFIX + f)).toList();
    }
}
