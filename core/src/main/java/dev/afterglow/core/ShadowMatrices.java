package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Vector3fc;

/**
 * The view and projection the shadow map is drawn with, as OptiFine and Iris define them, in the legacy
 * convention (clip z from -w at the near plane to w at the far plane). Positions are relative to the camera.
 */
public record ShadowMatrices(Matrix4f modelView, Matrix4f modelViewInverse, Matrix4f projection, Matrix4f projectionInverse) {
    private static final float NEAR = 0.05f;
    private static final float FAR = 256f;

    public static ShadowMatrices compute(float celestialAngle, ShadowSettings settings, Vector3fc cameraPosition) {
        // The light is the sun by day and the moon by night: half a turn apart.
        float sunAngle = Celestial.sunAngle(celestialAngle);
        float shadowAngle = sunAngle < 0.5f ? sunAngle : sunAngle - 0.5f;
        float skyAngle = shadowAngle < 0.25f ? shadowAngle + 0.75f : shadowAngle - 0.25f;

        Matrix4f modelView = new Matrix4f()
            .translate(0f, 0f, -100f)
            .rotateX((float) Math.toRadians(90))
            .rotateZ((float) Math.toRadians(skyAngle * -360f))
            .rotateX((float) Math.toRadians(settings.sunPathRotation()));
        float interval = settings.intervalSize();
        if (interval > 0f) {
            // Snap the view's origin to a world grid, so the map's texels stay on the same blocks as the camera moves.
            float half = interval / 2f;
            modelView.translate(cameraPosition.x() % interval - half, cameraPosition.y() % interval - half,
                cameraPosition.z() % interval - half);
        }
        float h = settings.distance();
        Matrix4f projection = new Matrix4f().setOrtho(-h, h, -h, h, NEAR, FAR);
        return new ShadowMatrices(modelView, modelView.invert(new Matrix4f()), projection, projection.invert(new Matrix4f()));
    }
}
