package dev.afterglow.mod;

import dev.afterglow.core.Jitter;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector2fc;

/**
 * This frame's TAAU offset: set at the start of the level, multiplied into the projection the game draws the level
 * with (see GameRendererMixin), and read by the frame state for the pack's matrices. Zero without TAAU.
 * -Dafterglow.jitterTest=DX,DY uses that constant offset in render pixels instead of the sequence: with TAAU's pass
 * off the whole level moves by it; with the pass on the picture must not move.
 */
public final class TaauJitter {
    private static final float[] TEST = parse(System.getProperty("afterglow.jitterTest"));
    private static final Vector2f PIXELS = new Vector2f();
    private static final Vector2f NDC = new Vector2f();
    private static int index;

    private TaauJitter() {}

    private static float[] parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String[] parts = text.split(",");
        return new float[] {Float.parseFloat(parts[0].strip()), parts.length > 1 ? Float.parseFloat(parts[1].strip()) : 0f};
    }

    public static void begin(boolean on, int renderWidth, int renderHeight) {
        if (!on || renderWidth <= 0 || renderHeight <= 0) {
            PIXELS.zero();
            NDC.zero();
            return;
        }
        if (TEST != null) {
            PIXELS.set(TEST[0], TEST[1]);
        } else {
            Jitter.offset(index++, PIXELS);
        }
        Jitter.toNdc(PIXELS, renderWidth, renderHeight, NDC);
    }

    /** The level's projection with this frame's offset; the same matrix, changed in place. */
    public static Matrix4f apply(Matrix4f projection) {
        return NDC.x == 0f && NDC.y == 0f ? projection : Jitter.apply(projection, NDC.x, NDC.y);
    }

    public static Vector2fc pixels() {
        return PIXELS;
    }
}
