package dev.afterglow.core;

import org.joml.Matrix4fc;
import org.joml.Vector3fc;

public record FrameState(
    float viewWidth, float viewHeight, float aspectRatio, float near, float far,
    int frameCounter, float frameTime, float frameTimeCounter,
    int worldTime, int worldDay, float rainStrength, float wetness, int isEyeInWater,
    float eyeAltitude, float sunAngle,
    Vector3fc cameraPosition, Vector3fc previousCameraPosition,
    Vector3fc sunPosition, Vector3fc moonPosition, Vector3fc shadowLightPosition, Vector3fc upPosition,
    Vector3fc fogColor, Vector3fc skyColor,
    Matrix4fc gbufferModelView, Matrix4fc gbufferModelViewInverse, Matrix4fc gbufferPreviousModelView,
    Matrix4fc gbufferProjection, Matrix4fc gbufferProjectionInverse, Matrix4fc gbufferPreviousProjection) {}
