package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class FrameStates {
    private FrameStates() {}

    public static FrameState compute(FrameInputs in, FrameState previous) {
        DepthConvention convention = DepthConvention.detect(in.vanillaProjection(), in.zZeroToOne());
        Matrix4f projection = convention.toLegacyProjection(in.vanillaProjection(), new Matrix4f());
        Matrix4f modelView = new Matrix4f(in.viewRotation());
        Vector3f camera = new Vector3f(in.cameraPosition());

        float angle = Celestial.celestialAngle(in.dayTime());
        float sunAngle = Celestial.sunAngle(angle);
        Vector3f sun = Celestial.sunDirection(modelView, angle, new Vector3f());
        Vector3f moon = new Vector3f(sun).negate();
        Vector3f up = modelView.transformDirection(new Vector3f(0, 100, 0));
        float daylight = Math.clamp((float) Math.cos(angle * Math.PI * 2) * 2f + 0.5f, 0f, 1f);

        return new FrameState(
            in.width(), in.height(), (float) in.width() / in.height(),
            projection.m32() / (projection.m22() - 1f), in.far(),
            in.frameCounter(), in.frameTime(), in.frameTimeCounter(),
            (int) Math.floorMod(in.dayTime(), 24000L), (int) Math.floorDiv(in.dayTime(), 24000L),
            in.rain(), in.rain(), in.eyeInWater(), camera.y, sunAngle,
            camera, previous == null ? camera : previous.cameraPosition(),
            sun, moon, sunAngle < 0.5f ? sun : moon, up,
            new Vector3f(0.75f, 0.85f, 1.0f).mul(daylight), new Vector3f(0.47f, 0.65f, 1.0f).mul(daylight),
            modelView, modelView.invert(new Matrix4f()),
            previous == null ? modelView : previous.gbufferModelView(),
            projection, projection.invert(new Matrix4f()),
            previous == null ? projection : previous.gbufferProjection());
    }
}
