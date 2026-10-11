package dev.afterglow.core;

import org.joml.Matrix4fc;
import org.joml.Vector3fc;

/**
 * What the mod reads from the game for one frame. fogColor is null when the game's fog colour is not known.
 * eyeBlockLight and eyeSkyLight are the light levels at the camera, scaled to 0..240 as packs expect.
 * shadow is null for a pack with no shadow settings.
 */
public record FrameInputs(
    int width, int height, Matrix4fc vanillaProjection, boolean zZeroToOne, Matrix4fc viewRotation,
    Vector3fc cameraPosition, float far, long dayTime, float rain, int eyeInWater,
    int frameCounter, float frameTime, float frameTimeCounter,
    float fogStart, float fogEnd, Vector3fc fogColor, int eyeBlockLight, int eyeSkyLight,
    float screenBrightness, float cloudHeight, ShadowSettings shadow) {}
