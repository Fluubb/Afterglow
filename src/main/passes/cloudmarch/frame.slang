// The cloud march's frame block, at binding 0 of both its entry points: every value the built-in pack's Cumulus
// march and history read (deferred1_a.csh and deferred1_b.csh, which this pass replaced), under the names the pack's
// uniform block gives them. core's CloudFrame fills it from the same readers as that block, so the values are the
// same to the bit; CloudFrameTest checks its offsets against the manifest the build reads back from the SPIR-V.
// The pack's custom uniforms are float4 each, as its pool of them is; a float uniform is .x, a vec3 .xyz.

struct CloudFrame
{
    column_major float4x4 gbufferModelViewInverse;
    column_major float4x4 gbufferProjection;
    column_major float4x4 gbufferProjectionInverse;
    column_major float4x4 gbufferPreviousModelView;
    column_major float4x4 gbufferPreviousProjection;

    float4 agAirMix;
    float4 agCloudBase;
    float4 agCloudMix;
    float4 agCloudMix2;
    float4 agCloudTint;
    float4 agCloudWrap;
    float4 agClouds;
    float4 agCold;
    float4 agCumulus;
    float4 agFogDensity;
    float4 agFogMood;
    float4 agFogTint;
    float4 agGiantForm;
    float4 agHot;
    float4 agHumid;
    float4 agMoonStrength;
    float4 agMountain;
    float4 agMountainRange;
    float4 agSkyStrength;
    float4 agSkyTint;
    float4 agSkyWeather;
    float4 agSunStrength;
    float4 agSunTint;
    float4 agTwilight;
    float4 agTwilight2;
    float4 agWisps;

    float3 cameraPosition;
    float near;
    float3 previousCameraPosition;
    float far;
    float3 sunPosition;
    float frameTimeCounter;
    float3 shadowLightPosition;
    float afterglowWorldSeconds;
    float3 upPosition;
    float rainStrength;
    float3 fogColor;
    float wetness;

    float viewWidth;   // the render's size (the level, under Render Scale)
    float viewHeight;
    float thunderStrength;
    float cloudHeight;
    int frameCounter;
    int worldTime;
    int worldDay;
    int isEyeInWater;
    int2 eyeBrightnessSmooth;
};

[[vk::binding(0, 0)]] ConstantBuffer<CloudFrame> frame;
