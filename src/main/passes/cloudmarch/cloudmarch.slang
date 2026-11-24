// The built-in pack's Cumulus clouds at low resolution (src/main/passes/cloudmarch), replacing its deferred1_a.csh
// (march) and deferred1_b.csh (history). CloudMarchPass.java binds the images and fills the frame block.
// Stubs until the port: each reads every member of the frame block, so none is dropped from the manifest.
import cloudmarch.frame;

[[vk::binding(1, 0)]] [[vk::image_format("rgba16f")]] RWTexture2D<float4> raw;

float4 everyMember()
{
    float4 s = frame.gbufferModelViewInverse[0] + frame.gbufferProjection[0] + frame.gbufferProjectionInverse[0]
        + frame.gbufferPreviousModelView[0] + frame.gbufferPreviousProjection[0];
    s += frame.agAirMix + frame.agCloudTint + frame.agCloudWrap + frame.agClouds + frame.agCold + frame.agCumulus
        + frame.agFogDensity + frame.agFogMood + frame.agFogTint + frame.agHot + frame.agMoonStrength + frame.agMountain
        + frame.agMountainRange + frame.agSkyStrength + frame.agSkyTint + frame.agSunStrength + frame.agSunTint
        + frame.agTwilight + frame.agTwilight2;
    s.xyz += frame.cameraPosition + frame.previousCameraPosition + frame.sunPosition + frame.shadowLightPosition
        + frame.upPosition + frame.fogColor;
    s.w += frame.near + frame.far + frame.frameTimeCounter + frame.afterglowWorldSeconds + frame.rainStrength
        + frame.wetness + frame.viewWidth + frame.viewHeight + frame.thunderStrength + frame.cloudHeight
        + float(frame.frameCounter + frame.worldTime + frame.worldDay + frame.isEyeInWater
        + frame.eyeBrightnessSmooth.x + frame.eyeBrightnessSmooth.y);
    return s;
}

[shader("compute")]
[numthreads(8, 8, 1)]
void march(uint3 id : SV_DispatchThreadID)
{
    raw[id.xy] = everyMember();
}

[shader("compute")]
[numthreads(8, 8, 1)]
void history(uint3 id : SV_DispatchThreadID)
{
    raw[id.xy] = everyMember();
}
