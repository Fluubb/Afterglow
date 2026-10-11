package dev.afterglow.mod;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * What the game multiplies into the level's projection this frame: view bobbing and the hurt tilt. Identity
 * when the hook that reads it did not apply, which leaves packs with the view they had before it existed.
 */
public final class ViewBob {
    /**
     * -Dafterglow.testRoll=DEGREES rolls the view as bobbing does, standing still: a pack that reads the view
     * correctly tilts its sky, clouds and reflections with the world.
     */
    public static final float TEST_ROLL = (float) Math.toRadians(Float.parseFloat(System.getProperty("afterglow.testRoll", "0")));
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
