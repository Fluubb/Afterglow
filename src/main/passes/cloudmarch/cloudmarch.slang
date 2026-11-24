// The built-in pack's Cumulus clouds at low resolution (src/main/passes/cloudmarch), replacing its deferred1_a.csh
// (march) and deferred1_b.csh (history), copied from them line for line; CloudMarchDeviceTest runs that GLSL against
// this pass and wants the same bits. CloudMarchPass.java binds the images (the history pair this frame writes is
// hist{frameCounter & 1}, last frame's the other, as deferred1_b chose) and fills the frame block.
import cloudmarch.frame;
import cloudmarch.temporal;

// The depth of the scene, read texel by texel (the pack's depthtex0).
[[vk::binding(1, 0)]] Sampler2D depth;
// The march, this frame: premultiplied colour and cover; the distance (1e6 none, -1 covered by land).
[[vk::binding(2, 0)]] [[vk::image_format("rgba16f")]] RWTexture2D<float4> raw;
[[vk::binding(3, 0)]] [[vk::image_format("r32f")]] RWTexture2D<float> rawd;
// The history this frame writes, and last frame's.
[[vk::binding(4, 0)]] [[vk::image_format("rgba16f")]] RWTexture2D<float4> histOut;
[[vk::binding(5, 0)]] [[vk::image_format("r32f")]] RWTexture2D<float> histdOut;
[[vk::binding(6, 0)]] Sampler2D histIn;
[[vk::binding(7, 0)]] Sampler2D histdIn;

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

// Stub until the march is ported.
[shader("compute")]
[numthreads(8, 8, 1)]
void march(uint3 id : SV_DispatchThreadID)
{
    raw[id.xy] = everyMember();
}

// deferred1_b.csh main(): each texel takes last frame's history from where its cloud was on screen then, held to what
// this frame's march found round it, and blends a little of this frame's march in; the history starts again from
// the march when its place was off screen or the camera jumped.
[shader("compute")]
[numthreads(8, 8, 1)]
void history(uint3 id : SV_DispatchThreadID)
{
    int2 texel = int2(id.xy);
    uint width, height;
    raw.GetDimensions(width, height);
    int2 size = int2(int(width), int(height));
    if (any(texel >= size))
    {
        return;
    }
    float4 current = raw[texel];
    float currentD = rawd[texel];
    // What this frame's march found round the texel, where it saw the clouds: the least and most of each channel,
    // and the nearest and farthest cloud.
    float4 lo = float4(1e9);
    float4 hi = float4(-1e9);
    float nearest = 1e6;
    float farthest = 0.0;
    for (int y = -1; y <= 1; y++)
    {
        for (int x = -1; x <= 1; x++)
        {
            int2 t = clamp(texel + int2(x, y), int2(0), size - 1);
            float d = rawd[t];
            if (d < 0.0)
            {
                continue;
            }
            float4 c = raw[t];
            lo = min(lo, c);
            hi = max(hi, c);
            nearest = min(nearest, d);
            if (cloudHasDistance(d))
            {
                farthest = max(farthest, d);
            }
        }
    }

    // Where this texel's cloud was last frame: taken at its own distance, else the nearest round it, else far off.
    float reach = cloudHasDistance(currentD) ? currentD : (cloudHasDistance(nearest) ? nearest : 1e4);
    float4 view = mul(frame.gbufferProjectionInverse, float4(float3(cloudLowUv(texel), 1.0) * 2.0 - 1.0, 1.0));
    float3 dir = normalize(mul((float3x3)frame.gbufferModelViewInverse, view.xyz / view.w));
    float2 before = cloudPreviousUv(frame.cameraPosition + dir * reach);
    bool reset = any(before < float2(0.0)) || any(before > float2(1.0))
        || distance(frame.cameraPosition, frame.previousCameraPosition) > 32.0;
    float2 q = cloudLowCoord(before);
    float2 at = (q + 0.5) / float2(size);
    int2 nearestTexel = clamp(int2(floor(q + 0.5)), int2(0), size - 1);
    float4 history = histIn.SampleLevel(at, 0.0);
    float historyD = histdIn.Load(int3(nearestTexel, 0)).r;
    if (any(isnan(history)) || any(isinf(history)))
    {
        reset = true;
    }
    // The history's distance is held to what the march found round the texel too, as its colour is.
    if (cloudHasDistance(historyD) && cloudHasDistance(nearest))
    {
        historyD = clamp(historyD, nearest, farthest);
    }

    float4 result;
    float resultD;
    if (currentD < 0.0)
    {
        // Land covers the block: keep what the history holds, marked covered (-1).
        result = reset ? float4(0.0) : history;
        resultD = -1.0;
    }
    else
    {
        float w = reset ? 1.0 : cloudHistoryWeight();
        history = clamp(history, lo, hi);
        result = lerp(history, current, w);
        // The distance, weighted by how much of the cloud each brings; where neither knows one, the nearest cloud
        // round the texel.
        float hd = cloudHasDistance(historyD) ? historyD : currentD;
        float cd = cloudHasDistance(currentD) ? currentD : hd;
        float ha = history.a * (1.0 - w);
        float ca = current.a * w;
        if (result.a <= 1e-3)
        {
            resultD = 1e6;
        }
        else if (ha + ca > 1e-4 && cloudHasDistance(hd))
        {
            resultD = (ha * hd + ca * cd) / (ha + ca);
        }
        else
        {
            resultD = nearest;
        }
        // Over land, the cloud lies in front of it.
        float sceneDepth = 0.0;
        int2 last = int2(cloudScreenSize()) - 1;
        for (int y = 0; y < cloudStep(); y++)
        {
            for (int x = 0; x < cloudStep(); x++)
            {
                sceneDepth = max(sceneDepth, depth.Load(int3(min(texel * cloudStep() + int2(x, y), last), 0)).r);
            }
        }
        if (sceneDepth < 1.0 && cloudHasDistance(resultD))
        {
            float4 land = mul(frame.gbufferProjectionInverse, float4(float3(cloudLowUv(texel), sceneDepth) * 2.0 - 1.0, 1.0));
            resultD = min(resultD, length(land.xyz / land.w));
        }
        // Cloud with no distance would pass for none over every pixel, near land too: none is kept.
        if (!cloudHasDistance(resultD))
        {
            result = float4(0.0);
            resultD = 1e6;
        }
    }
    histOut[texel] = result;
    histdOut[texel] = resultD;
}
