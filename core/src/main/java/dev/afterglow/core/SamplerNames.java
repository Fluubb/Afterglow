package dev.afterglow.core;

import java.util.Map;

public final class SamplerNames {
    /** The scene's depth at the end of the level. */
    public static final int DEPTH = -1;
    public static final int UNSUPPORTED = -2;
    /** The scene's depth before translucent geometry, when a deferred stage captured it; otherwise as DEPTH. */
    public static final int DEPTH_NO_TRANSLUCENTS = -3;
    /** The pack's noise texture from shaders.properties. */
    public static final int NOISE = -4;

    private static final Map<String, Integer> NAMES = Map.ofEntries(
        Map.entry("gcolor", 0), Map.entry("gdepth", 1), Map.entry("gnormal", 2), Map.entry("composite", 3),
        Map.entry("gaux1", 4), Map.entry("gaux2", 5), Map.entry("gaux3", 6), Map.entry("gaux4", 7),
        Map.entry("depthtex0", DEPTH), Map.entry("gdepthtex", DEPTH),
        Map.entry("depthtex1", DEPTH_NO_TRANSLUCENTS), Map.entry("depthtex2", DEPTH_NO_TRANSLUCENTS),
        Map.entry("noisetex", NOISE));

    private SamplerNames() {}

    public static int resolve(String name) {
        if (name.length() == 9 && name.startsWith("colortex")) {
            char c = name.charAt(8);
            return c >= '0' && c <= '7' ? c - '0' : UNSUPPORTED;
        }
        return NAMES.getOrDefault(name, UNSUPPORTED);
    }
}
