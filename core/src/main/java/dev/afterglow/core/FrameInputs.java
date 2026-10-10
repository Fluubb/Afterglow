package dev.afterglow.core;

import org.joml.Matrix4fc;
import org.joml.Vector3fc;

public record FrameInputs(
    int width, int height, Matrix4fc vanillaProjection, boolean zZeroToOne, Matrix4fc viewRotation,
    Vector3fc cameraPosition, float far, long dayTime, float rain, int eyeInWater,
    int frameCounter, float frameTime, float frameTimeCounter) {}
