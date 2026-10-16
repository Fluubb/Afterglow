package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector2fc;

/**
 * The sub-pixel offsets TAAU draws the level with: Halton(2,3) over SAMPLES frames, in render pixels around the pixel
 * centre. Applied to a projection as a translation after it, so every point moves by the same amount on screen.
 */
public final class Jitter {
    public static final int SAMPLES = 16;

    private Jitter() {}

    /** The radical inverse of index in base: 1 -> 1/base, 2 -> 2/base, and so on. index starts at 1. */
    public static float halton(int index, int base) {
        float f = 1f;
        float r = 0f;
        int i = index;
        while (i > 0) {
            f /= base;
            r += f * (i % base);
            i /= base;
        }
        return r;
    }

    /** This frame's offset in render pixels, each component in [-0.5, 0.5). */
    public static Vector2f offset(int frame, Vector2f dest) {
        int index = Math.floorMod(frame, SAMPLES) + 1;
        return dest.set(halton(index, 2) - 0.5f, halton(index, 3) - 0.5f);
    }

    /** An offset in render pixels as normalised device units: two units span the picture. */
    public static Vector2f toNdc(Vector2fc pixels, int width, int height, Vector2f dest) {
        return dest.set(2f * pixels.x() / width, 2f * pixels.y() / height);
    }

    /** Moves what projection draws by (ndcX, ndcY) after the perspective divide; changes and returns projection. */
    public static Matrix4f apply(Matrix4f projection, float ndcX, float ndcY) {
        return new Matrix4f().translation(ndcX, ndcY, 0f).mul(projection, projection);
    }
}
