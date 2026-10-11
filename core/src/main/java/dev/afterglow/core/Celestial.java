package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

public final class Celestial {
    private Celestial() {}

    /** 0 at noon, 0.5 at midnight, as vanilla computes it from the day clock. */
    public static float celestialAngle(long dayTime) {
        double d = dayTime / 24000.0 - 0.25;
        d -= Math.floor(d);
        double e = 0.5 - Math.cos(d * Math.PI) / 2.0;
        return (float) ((d * 2.0 + e) / 3.0);
    }

    /** The legacy sunAngle uniform: 0 at sunrise, 0.25 at noon, 0.5 at sunset. */
    public static float sunAngle(float celestialAngle) {
        return celestialAngle < 0.75f ? celestialAngle + 0.25f : celestialAngle - 0.75f;
    }

    /** View-space direction to the sun, length 100. */
    public static Vector3f sunDirection(Matrix4fc modelView, float celestialAngle, Vector3f dest) {
        return sunDirection(modelView, celestialAngle, 0f, dest);
    }

    /** As above, with the sun's path tilted by the pack's sunPathRotation, in degrees. */
    public static Vector3f sunDirection(Matrix4fc modelView, float celestialAngle, float sunPathRotation, Vector3f dest) {
        return new Matrix4f(modelView)
            .rotateY((float) Math.toRadians(-90))
            .rotateZ((float) Math.toRadians(sunPathRotation))
            .rotateX(celestialAngle * (float) (Math.PI * 2))
            .transformDirection(dest.set(0, 100, 0));
    }
}
