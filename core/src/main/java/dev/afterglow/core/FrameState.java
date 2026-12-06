package dev.afterglow.core;

import org.joml.Matrix4fc;
import org.joml.Vector2fc;
import org.joml.Vector2i;
import org.joml.Vector2ic;
import org.joml.Vector3fc;

/**
 * Everything the uniform block is written from. afterglowDepthScale and afterglowDepthOffset turn the depth the
 * game stores into the depth packs expect (0 near, 1 far); they are not pack uniforms. afterglowClipScale and
 * afterglowClipOffset are DepthConvention's: legacy clip z is the game's clip z times the scale plus w times the offset.
 * afterglowViewBob is the part of gbufferModelView the game keeps in its projection instead (see VertexLayout).
 * eyeBrightnessSmoothExact and caveLight are eased values kept
 * unrounded so that easing does not stall; rainFactor, eyeBrightnessM, eyeBrightnessM2, caveLight and
 * frameTimeSmooth are custom uniforms of Complementary Reimagined, provided by name (see FrameStates).
 * game is what the mod read about the player and the place they are in.
 * afterglowJitter is TAAU's offset this frame in render pixels; gbufferProjection includes it and
 * afterglowUnjitteredProjection does not. afterglowWorldSeconds is the clouds' clock in seconds, the game's clock smooth from frame
 * to frame that runs straight on through a time command (see FrameStates.smoothWorldSeconds).
 */
public record FrameState(
    float viewWidth, float viewHeight, float aspectRatio, float near, float far,
    int frameCounter, float frameTime, float frameTimeCounter,
    int worldTime, int worldDay, float rainStrength, float wetness, int isEyeInWater,
    float eyeAltitude, float sunAngle,
    Vector3fc cameraPosition, Vector3fc previousCameraPosition,
    Vector3fc sunPosition, Vector3fc moonPosition, Vector3fc shadowLightPosition, Vector3fc upPosition,
    Vector3fc fogColor, Vector3fc skyColor,
    Matrix4fc gbufferModelView, Matrix4fc gbufferModelViewInverse, Matrix4fc gbufferPreviousModelView,
    Matrix4fc gbufferProjection, Matrix4fc gbufferProjectionInverse, Matrix4fc gbufferPreviousProjection,
    float fogStart, float fogEnd, float screenBrightness, float cloudHeight,
    Vector2ic eyeBrightness, Vector2fc eyeBrightnessSmoothExact,
    float rainFactor, float eyeBrightnessM, float eyeBrightnessM2, float caveLight, float frameTimeSmooth,
    Matrix4fc shadowModelView, Matrix4fc shadowModelViewInverse, Matrix4fc shadowProjection, Matrix4fc shadowProjectionInverse,
    float afterglowDepthScale, float afterglowDepthOffset, float afterglowClipScale, float afterglowClipOffset,
    Matrix4fc afterglowViewBob, Matrix4fc afterglowViewBobInverse,
    Vector2fc afterglowJitter, Matrix4fc afterglowUnjitteredProjection, double afterglowWorldSeconds,
    GameValues game) {

    /** gl_Fog.scale: 1 / (end - start), and 0 when there is no distance between them. */
    public float fogScale() {
        return fogEnd == fogStart ? 0f : 1f / (fogEnd - fogStart);
    }

    public Vector2i eyeBrightnessSmooth() {
        return new Vector2i(Math.round(eyeBrightnessSmoothExact.x()), Math.round(eyeBrightnessSmoothExact.y()));
    }

    /** Complementary: if(isEyeInWater == 0, 1.0 - smooth(202, if(eyeAltitude < 5.0, eyeBrightness.y / 240.0, 1.0), 6, 12), 0.0) */
    public float isEyeInCave() {
        return isEyeInWater == 0 ? 1f - caveLight : 0f;
    }
}
