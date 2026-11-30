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
    public static final String SSBO = PREFIX + "SSBO";
    /** Compute programs run where images do: both are made directly on the game's Vulkan device. */
    public static final String COMPUTE_SHADERS = PREFIX + "COMPUTE_SHADERS";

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

    /** The version of Iris Afterglow answers to where it presents itself as Iris: 1.11.7, the one it was tried beside. */
    public static final String VERSION = "11107";

    /**
     * The macros for a device that can hold a pack's images. Afterglow then presents itself as Iris (IS_IRIS,
     * IRIS_VERSION), as packs only use their images on Iris; elsewhere it adds nothing.
     */
    public static java.util.Map<String, String> macros(boolean customImages) {
        return customImages ? java.util.Map.of(CUSTOM_IMAGES, "", SSBO, "", COMPUTE_SHADERS, "", "IS_IRIS", "",
                "IRIS_VERSION", VERSION)
            : java.util.Map.of();
    }

    /**
     * Features Afterglow has on every backend, though it defines no macro for them: a pack's translucent entity
     * program (gbuffers_entities_translucent) and blend settings per colour buffer (blend.PROGRAM.BUFFER).
     */
    public static final Set<String> ALWAYS = Set.of("ENTITY_TRANSLUCENT", "PER_BUFFER_BLENDING");

    /** The required features Afterglow does not have here: not always there, and with no macro among these. */
    public List<String> missing(Set<String> macroNames) {
        return required.stream().filter(f -> !ALWAYS.contains(f) && !macroNames.contains(PREFIX + f)).toList();
    }
}
