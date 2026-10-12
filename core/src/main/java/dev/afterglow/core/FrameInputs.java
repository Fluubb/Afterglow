package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3fc;

/**
 * What the mod reads from the game for one frame. fogColor is null when the game's fog colour is not known.
 * eyeBlockLight and eyeSkyLight are the light levels at the camera, scaled to 0..240 as packs expect.
 * shadow is null for a pack with no shadow settings. viewBob is what the game multiplies into the projection it
 * draws the level with (view bobbing and the hurt tilt); vanillaProjection is the projection without it.
 * game is what packs are told about the player and the place they are in.
 */
public record FrameInputs(
    int width, int height, Matrix4fc vanillaProjection, boolean zZeroToOne, Matrix4fc viewRotation,
    Vector3fc cameraPosition, float far, long dayTime, float rain, int eyeInWater,
    int frameCounter, float frameTime, float frameTimeCounter,
    float fogStart, float fogEnd, Vector3fc fogColor, int eyeBlockLight, int eyeSkyLight,
    float screenBrightness, float cloudHeight, ShadowSettings shadow, Matrix4fc viewBob, GameValues game) {
    /** A frame with nothing known about the player. */
    public FrameInputs(int width, int height, Matrix4fc vanillaProjection, boolean zZeroToOne, Matrix4fc viewRotation,
                       Vector3fc cameraPosition, float far, long dayTime, float rain, int eyeInWater,
                       int frameCounter, float frameTime, float frameTimeCounter,
                       float fogStart, float fogEnd, Vector3fc fogColor, int eyeBlockLight, int eyeSkyLight,
                       float screenBrightness, float cloudHeight, ShadowSettings shadow, Matrix4fc viewBob) {
        this(width, height, vanillaProjection, zZeroToOne, viewRotation, cameraPosition, far, dayTime, rain, eyeInWater,
            frameCounter, frameTime, frameTimeCounter, fogStart, fogEnd, fogColor, eyeBlockLight, eyeSkyLight,
            screenBrightness, cloudHeight, shadow, viewBob, GameValues.NONE);
    }

    /** A frame with no view bobbing. */
    public FrameInputs(int width, int height, Matrix4fc vanillaProjection, boolean zZeroToOne, Matrix4fc viewRotation,
                       Vector3fc cameraPosition, float far, long dayTime, float rain, int eyeInWater,
                       int frameCounter, float frameTime, float frameTimeCounter,
                       float fogStart, float fogEnd, Vector3fc fogColor, int eyeBlockLight, int eyeSkyLight,
                       float screenBrightness, float cloudHeight, ShadowSettings shadow) {
        this(width, height, vanillaProjection, zZeroToOne, viewRotation, cameraPosition, far, dayTime, rain, eyeInWater,
            frameCounter, frameTime, frameTimeCounter, fogStart, fogEnd, fogColor, eyeBlockLight, eyeSkyLight,
            screenBrightness, cloudHeight, shadow, new Matrix4f());
    }
}
