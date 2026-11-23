package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Which build of a native pass's entry point a device runs, and the values its constants are given. An entry point
 * may be built several ways (passes.properties variants), each needing some optional SPIR-V capabilities.
 */
public final class PassVariants {
    private PassVariants() {}

    /** variant is "" for the base build. */
    public record Choice(String variant, PassManifest manifest) {}

    /**
     * The variant that uses the most capabilities, all of which the device has; between equals, the first by name.
     * Empty when the device can run none of them.
     */
    public static Optional<Choice> pick(Map<String, PassManifest> variants, Set<String> deviceCaps) {
        Choice best = null;
        for (Map.Entry<String, PassManifest> e : new TreeMap<>(variants).entrySet()) {
            List<String> needs = e.getValue().capabilities();
            if (deviceCaps.containsAll(needs)
                    && (best == null || needs.size() > best.manifest().capabilities().size())) {
                best = new Choice(e.getKey(), e.getValue());
            }
        }
        return Optional.ofNullable(best);
    }

    /** The capabilities the variants need that the device lacks, by name: what to say when pick found none. */
    public static List<String> lacking(Map<String, PassManifest> variants, Set<String> deviceCaps) {
        Set<String> lacking = new TreeSet<>();
        for (PassManifest manifest : variants.values()) {
            for (String capability : manifest.capabilities()) {
                if (!deviceCaps.contains(capability)) {
                    lacking.add(capability);
                }
            }
        }
        return new ArrayList<>(lacking);
    }

    /** One value for each of the manifest's constants, in its order: the requested value, or else the default. */
    public static int[] constantValues(PassManifest manifest, Map<String, Integer> requested) {
        int[] values = new int[manifest.constants().size()];
        for (int i = 0; i < values.length; i++) {
            PassManifest.SpecConstant constant = manifest.constants().get(i);
            values[i] = requested.getOrDefault(constant.name(), constant.defaultValue());
        }
        return values;
    }
}
