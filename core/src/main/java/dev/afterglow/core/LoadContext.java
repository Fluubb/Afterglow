package dev.afterglow.core;

import java.util.Map;

/** What a pack load depends on besides the pack itself. */
public record LoadContext(String dimension, Map<String, String> optionOverrides, Map<String, String> macros) {
    public static final LoadContext DEFAULT = new LoadContext("minecraft:overworld", Map.of(), Map.of());
}
