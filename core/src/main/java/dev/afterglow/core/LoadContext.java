package dev.afterglow.core;

import java.util.Map;

/**
 * What a pack load depends on besides the pack itself. refusedPasses are native passes (PassCatalog names) left out
 * whatever the pack asks: ones the device could not make, so the pack is loaded again without their macros and takes
 * its own path without them.
 */
public record LoadContext(String dimension, Map<String, String> optionOverrides, Map<String, String> macros,
                          java.util.Set<String> refusedPasses) {
    public static final LoadContext DEFAULT = new LoadContext("minecraft:overworld", Map.of(), Map.of());

    public LoadContext(String dimension, Map<String, String> optionOverrides, Map<String, String> macros) {
        this(dimension, optionOverrides, macros, java.util.Set.of());
    }
}
