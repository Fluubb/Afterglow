package dev.afterglow.mod;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * What the game multiplies into the level's projection this frame: view bobbing and the hurt tilt. Identity
 * when the hook that reads it did not apply, which leaves packs with the view they had before it existed.
 */
public final class ViewBob {
    private static final Matrix4f CURRENT = new Matrix4f();

    private ViewBob() {}

    /** Called on the render thread before the level is drawn. */
    public static void set(Matrix4fc bob) {
        CURRENT.set(bob);
    }

    public static Matrix4fc current() {
        return CURRENT;
    }
}
