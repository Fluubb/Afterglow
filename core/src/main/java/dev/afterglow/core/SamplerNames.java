package dev.afterglow.core;

import java.util.Map;

public final class SamplerNames {
    /** The scene's depth at the end of the level, with the hand once it is drawn. */
    public static final int DEPTH = -1;
    public static final int UNSUPPORTED = -2;
    /**
     * The scene's depth before translucent geometry, when a deferred stage captured it; otherwise as DEPTH.
     * With the hand once it is drawn: what depthtex1 reads.
     */
    public static final int DEPTH_NO_TRANSLUCENTS = -3;
    /** The pack's noise texture from shaders.properties. */
    public static final int NOISE = -4;
    /** The shadow map: depth of everything that casts, depth of opaque casters only, and the two colour targets. */
    public static final int SHADOW_DEPTH0 = -5;
    public static final int SHADOW_DEPTH1 = -6;
    public static final int SHADOW_COLOR0 = -7;
    public static final int SHADOW_COLOR1 = -8;
    /** The scene's depth before translucent geometry and without the hand: what depthtex2 reads. */
    public static final int DEPTH_NO_HAND = -9;
    /**
     * The normal map of the texture being drawn. The game has none, so it reads as a flat surface (0.5, 0.5, 1, 1),
     * which is what a pack gets from OptiFine or Iris when the resource pack has no normal maps.
     */
    public static final int NORMALS = -10;
    /** How many colour buffers a pack has: colortex0 to colortex15. */
    public static final int COLOR_BUFFERS = 16;

    private static final Map<String, Integer> NAMES = Map.ofEntries(
        Map.entry("gcolor", 0), Map.entry("gdepth", 1), Map.entry("gnormal", 2), Map.entry("composite", 3),
        Map.entry("gaux1", 4), Map.entry("gaux2", 5), Map.entry("gaux3", 6), Map.entry("gaux4", 7),
        Map.entry("depthtex0", DEPTH), Map.entry("gdepthtex", DEPTH),
        Map.entry("depthtex1", DEPTH_NO_TRANSLUCENTS), Map.entry("depthtex2", DEPTH_NO_HAND),
        Map.entry("noisetex", NOISE), Map.entry("normals", NORMALS),
        Map.entry("shadowtex0", SHADOW_DEPTH0), Map.entry("shadow", SHADOW_DEPTH0), Map.entry("watershadow", SHADOW_DEPTH0),
        Map.entry("shadowtex1", SHADOW_DEPTH1),
        Map.entry("shadowcolor", SHADOW_COLOR0), Map.entry("shadowcolor0", SHADOW_COLOR0), Map.entry("shadowcolor1", SHADOW_COLOR1));

    private SamplerNames() {}

    public static int resolve(String name) {
        if (name.startsWith("colortex")) {
            String digits = name.substring(8);
            if (digits.isEmpty() || digits.length() > 2 || !digits.chars().allMatch(c -> c >= '0' && c <= '9')) {
                return UNSUPPORTED;
            }
            int buffer = Integer.parseInt(digits);
            return buffer < COLOR_BUFFERS ? buffer : UNSUPPORTED;
        }
        return NAMES.getOrDefault(name, UNSUPPORTED);
    }

    public static boolean isShadow(int slot) {
        return slot <= SHADOW_DEPTH0 && slot >= SHADOW_COLOR1;
    }

    /** As resolve(name), knowing the program's other samplers: with watershadow present, shadow excludes translucents. */
    public static int resolve(String name, java.util.Collection<String> programSamplers) {
        return name.equals("shadow") && programSamplers.contains("watershadow") ? SHADOW_DEPTH1 : resolve(name);
    }
}
