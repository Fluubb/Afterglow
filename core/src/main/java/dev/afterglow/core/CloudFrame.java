package dev.afterglow.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The cloud march's uniform block (src/main/passes/cloudmarch/frame.slang), std140: every value the built-in pack's
 * Cumulus march and history read, under the names the pack's uniform block (UniformLayout) gives them. The standard
 * members are copied byte for byte from a block UniformLayout writes, so the pass reads exactly what the pack's GLSL
 * read; the custom uniforms are copied whole (four floats) from the pool. The offsets are checked against the block
 * the build reads back from the SPIR-V (CloudFrameTest).
 */
public final class CloudFrame {
    private CloudFrame() {}

    public static final int SIZE = 880;

    /** The custom uniforms the block holds, as float4 each, in the order the block has them. */
    static final String[] CUSTOM = {"agAirMix", "agCloudBase", "agCloudMix", "agCloudMix2", "agCloudTint", "agCloudWrap",
        "agClouds", "agCold", "agCumulus", "agFogDensity", "agFogMood", "agFogTint", "agGiantForm", "agHot", "agHumid",
        "agMoonStrength", "agMountain", "agMountainRange", "agSkyStrength", "agSkyTint", "agSkyWeather", "agSunStrength",
        "agSunTint", "agTwilight", "agTwilight2", "agWisps"};

    private static final Map<String, Integer> SIZES = new LinkedHashMap<>();

    /** Where each member starts, by its name in the block. */
    public static final Map<String, Integer> OFFSETS;

    static {
        Map<String, Integer> offsets = new LinkedHashMap<>();
        String[] matrices = {"gbufferModelViewInverse", "gbufferProjection", "gbufferProjectionInverse",
            "gbufferPreviousModelView", "gbufferPreviousProjection"};
        int at = 0;
        for (String m : matrices) {
            offsets.put(m, at);
            SIZES.put(m, 64);
            at += 64;
        }
        for (String c : CUSTOM) {
            offsets.put(c, at);
            SIZES.put(c, 16);
            at += 16;
        }
        String[][] pairs = {{"cameraPosition", "near"}, {"previousCameraPosition", "far"},
            {"sunPosition", "frameTimeCounter"}, {"shadowLightPosition", "afterglowWorldSeconds"},
            {"upPosition", "rainStrength"}, {"fogColor", "wetness"}};
        for (String[] pair : pairs) {
            offsets.put(pair[0], at);
            SIZES.put(pair[0], 12);
            offsets.put(pair[1], at + 12);
            SIZES.put(pair[1], 4);
            at += 16;
        }
        for (String s : new String[] {"viewWidth", "viewHeight", "thunderStrength", "cloudHeight", "frameCounter",
                "worldTime", "worldDay", "isEyeInWater"}) {
            offsets.put(s, at);
            SIZES.put(s, 4);
            at += 4;
        }
        offsets.put("eyeBrightnessSmooth", at);
        SIZES.put("eyeBrightnessSmooth", 8);
        OFFSETS = java.util.Collections.unmodifiableMap(offsets);
    }

    /** A member's size in bytes. */
    public static int sizeOf(String name) {
        return SIZES.get(name);
    }

    /** The standard block is written here first; only from the render thread, or a test's. */
    private static final ThreadLocal<ByteBuffer> STANDARD = ThreadLocal.withInitial(() ->
        ByteBuffer.allocate(UniformLayout.STANDARD.size()).order(ByteOrder.nativeOrder()));

    /**
     * Fills the block at out's start, in out's byte order, leaving its position alone. renderWidth and renderHeight
     * are the size the level is drawn at (viewWidth and viewHeight). custom is the pack's pool of custom uniforms,
     * four floats a slot, and slots where each is by name; a uniform the pack has not got reads as 0.
     */
    public static void write(ByteBuffer out, FrameState state, int renderWidth, int renderHeight, float[] custom,
                             Map<String, Integer> slots) {
        ByteBuffer block = STANDARD.get().order(out.order());
        UniformLayout.STANDARD.write(state, block);
        UniformLayout.STANDARD.writeViewSize(block, renderWidth, renderHeight);
        for (Map.Entry<String, Integer> member : OFFSETS.entrySet()) {
            String name = member.getKey();
            int to = member.getValue();
            if (UniformLayout.STANDARD.has(name)) {
                int from = UniformLayout.STANDARD.offsetOf(name);
                for (int i = 0; i < SIZES.get(name); i++) {
                    out.put(to + i, block.get(from + i));
                }
            } else {
                Integer slot = slots.get(name);
                for (int i = 0; i < 4; i++) {
                    int index = slot == null ? -1 : slot * 4 + i;
                    out.putFloat(to + i * 4, index < 0 || index >= custom.length ? 0f : custom[index]);
                }
            }
        }
    }
}
