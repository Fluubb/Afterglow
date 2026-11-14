package dev.afterglow.core;

import java.nio.ByteBuffer;
import java.util.Map;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The uniform block every native pass has at binding 0 (src/main/passes/common/frame.slang), std140. The offsets
 * here are checked against the block the build reads back from the SPIR-V (PassFrameTest).
 */
public final class PassFrame {
    private PassFrame() {}

    public static final int SIZE = 48;

    /** Where each member starts, by its name in the block. */
    public static final Map<String, Integer> OFFSETS = Map.of(
        "viewSize", 0, "exposureMix", 16, "frameTime", 32, "exposureDarken", 36, "sunHeight", 40, "twilight", 44);

    /**
     * Fills the block at out's start, in out's byte order, leaving its position alone. renderWidth and renderHeight
     * are the size the level is drawn at. custom is the pack's pool of custom uniforms, four floats a slot, and
     * slots where each is by name, as CustomUniforms gives them; a uniform the pack has not got reads as 0.
     */
    public static void write(ByteBuffer out, FrameState state, int renderWidth, int renderHeight, float[] custom,
                             Map<String, Integer> slots) {
        float width = Math.max(1, renderWidth);
        float height = Math.max(1, renderHeight);
        out.putFloat(0, width).putFloat(4, height).putFloat(8, 1f / width).putFloat(12, 1f / height);
        for (int i = 0; i < 4; i++) {
            out.putFloat(16 + i * 4, custom(custom, slots, "agExposureMix", i));
        }
        out.putFloat(32, state.frameTime());
        out.putFloat(36, custom(custom, slots, "agExposureDarken", 0));
        out.putFloat(40, sunHeight(state.sunPosition(), state.upPosition()));
        out.putFloat(44, custom(custom, slots, "agTwilight", 0));
    }

    /** The sine of the sun's height above the horizon, as the pack's lib/sky.glsl sunHeight(): 0 with no direction. */
    public static float sunHeight(Vector3fc sun, Vector3fc up) {
        if (sun.lengthSquared() == 0f || up.lengthSquared() == 0f) {
            return 0f;
        }
        return new Vector3f(sun).normalize().dot(new Vector3f(up).normalize());
    }

    private static float custom(float[] custom, Map<String, Integer> slots, String name, int component) {
        Integer slot = slots.get(name);
        int index = slot == null ? -1 : slot * 4 + component;
        return index < 0 || index >= custom.length ? 0f : custom[index];
    }
}
