// The built-in pack's Cumulus clouds at low resolution (src/main/passes/cloudmarch), replacing its deferred1_a.csh
// (march) and deferred1_b.csh (history), copied from them line for line; CloudMarchDeviceTest runs that GLSL against
// this pass and wants the same bits. CloudMarchPass.java binds the images (the history pair this frame writes is
// hist{frameCounter & 1}, last frame's the other, as deferred1_b chose) and fills the frame block.
import cloudmarch.frame;
import cloudmarch.temporal;
import cloudmarch.inputs;
import cloudmarch.clouds;
import cloudmarch.cumulus;
import cloudmarch.march;
import cloudmarch.mountain;
import cloudmarch.fog;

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

// deferred1_a.csh viewPosition() (lib/view.glsl): the view-space position at a screen position and depth.
float3 viewPosition(float2 uv, float sceneDepth)
{
    float4 p = mul(frame.gbufferProjectionInverse, float4(float3(uv, sceneDepth) * 2.0 - 1.0, 1.0));
    return p.xyz / p.w;
}

// temporal.glsl cloudMarchPastLand(): whether the march of a texel goes on past the land in its block (farthest
// pixel at depth landDepth, below 1), for deferred2 to lay the clouds behind the land over the share of it the haze
// and the edge of the loaded world hide. The march asks with 0.01, the history with half that.
bool cloudMarchPastLand(int2 lowTexel, float landDepth, float threshold)
{
    float4 land = mul(frame.gbufferProjectionInverse, float4(float3(cloudLowUv(lowTexel), landDepth) * 2.0 - 1.0, 1.0));
    float3 viewPos = land.xyz / land.w;
    float d = length(viewPos);
    float3 worldRay = mul((float3x3)frame.gbufferModelViewInverse, viewPos);
    if (frame.cameraPosition.y >= cloudAltitude() || worldRay.y <= 0.0
        || shellHits(frame.cameraPosition.y, worldRay.y / d, cloudAltitude()).x < d)
    {
        return false;
    }
    float edge = worldEdgeFade(worldRay);
    return edge + backdropHazeLean(viewPos, worldRay, d, edge) >= threshold;
}

// deferred1_a.csh main(): one pixel of each block of the screen a frame, a different one each frame, marched as far
// as the farthest thing the block shows; then the low mountain band, to the nearest land in the block.
[shader("compute")]
[numthreads(8, 8, 1)]
void march(uint3 id : SV_DispatchThreadID)
{
    int2 texel = int2(id.xy);
    uint width, height;
    raw.GetDimensions(width, height);
    if (any(texel >= int2(int(width), int(height))))
    {
        return;
    }
    cloudPixel = cloudJitterPixel(texel);
    cloudFrameStart();
    // The farthest thing in the block.
    int2 last = int2(cloudScreenSize()) - 1;
    float sceneDepth = 0.0;
    // And the nearest, for the low mountain cloud.
    float nearDepth = 1.0;
    for (int y = 0; y < cloudStep(); y++)
    {
        for (int x = 0; x < cloudStep(); x++)
        {
            float z = depth.Load(int3(min(texel * cloudStep() + int2(x, y), last), 0)).r;
            sceneDepth = max(sceneDepth, z);
            nearDepth = min(nearDepth, z);
        }
    }
    float2 uv = (float2(cloudPixel) + cloudJitterOffset()) / cloudScreenSize();
    float3 viewDir = normalize(viewPosition(uv, 1.0));
    float sceneDistance = sceneDepth >= 1.0 ? 1e9 : length(viewPosition(uv, sceneDepth));
    // Land whose share deferred2 shows the clouds behind: marched on past it.
    bool pastLand = sceneDepth < 1.0 && cloudMarchPastLand(texel, sceneDepth, 0.01);

    float4 clouds = cloudsTo(viewDir, pastLand ? 1e9 : sceneDistance);
    float d = clouds.a > 0.0 ? cloudMarchDistance : 1e6;
    // Land covering the whole block nearer than where the ray meets the cloud layer: covered (-1).
    float3 dir = mul((float3x3)frame.gbufferModelViewInverse, viewDir);
    float2 span = layerSpan(frame.cameraPosition.y, dir.y, cloudAltitude(), cumulusLayerTop());
    if (span.x >= 0.0 && sceneDistance < span.x && !pastLand)
    {
        d = -1.0;
    }
    // The low cloud on the mountain slopes, in front of the land, laid with the clouds front to back.
    float bandD;
    bool bandMarched;
    float nearDistance = nearDepth >= 1.0 ? 1e9 : length(viewPosition(uv, nearDepth));
    float4 band = marchMountainClouds(viewDir, dir, nearDistance, bandD, bandMarched);
    // The band in front of land the march went past: it alone is kept.
    if (pastLand && band.a > 0.0)
    {
        d = -1.0;
    }
    if (band.a <= 0.0 && bandMarched && d < 0.0)
    {
        d = 1e6;
    }
    else if (band.a > 0.0)
    {
        if (d < 0.0 || clouds.a <= 0.0)
        {
            clouds = band;
            d = bandD;
        }
        else
        {
            float weight = band.a + clouds.a;
            d = (band.a * bandD + clouds.a * d) / weight;
            clouds = bandD < cloudMarchDistance ? band + clouds * (1.0 - band.a) : clouds + band * (1.0 - clouds.a);
        }
    }
    raw[texel] = clouds;
    rawd[texel] = d;
}

// deferred1_b.csh main(): each texel takes last frame's history from where its cloud was on screen then, held to what
// this frame's march found round it, and blends a little of this frame's march in; the history starts again from
// the march when its place was off screen or the camera jumped.
// The march round each work group's 8 x 8 texels and a border of one, read once into shared memory: each texel then
// reads its 3 x 3 neighbourhood from there instead of from the images (18 reads a texel down to about 3). The
// border is clamped to the image as the original's reads are, so every value read is the same.
static const int TILE = 10;
groupshared float4 tileRaw[TILE * TILE];
groupshared float tileRawd[TILE * TILE];

[shader("compute")]
[numthreads(8, 8, 1)]
void history(uint3 id : SV_DispatchThreadID, uint3 local : SV_GroupThreadID, uint3 group : SV_GroupID,
             uint index : SV_GroupIndex)
{
    int2 texel = int2(id.xy);
    uint width, height;
    raw.GetDimensions(width, height);
    int2 size = int2(int(width), int(height));
    int2 origin = int2(group.xy) * 8 - 1;
    for (int i = int(index); i < TILE * TILE; i += 64)
    {
        int2 t = clamp(origin + int2(i % TILE, i / TILE), int2(0), size - 1);
        tileRaw[i] = raw[t];
        tileRawd[i] = rawd[t];
    }
    GroupMemoryBarrierWithGroupSync();
    if (any(texel >= size))
    {
        return;
    }
    int centre = (int(local.y) + 1) * TILE + int(local.x) + 1;
    float4 current = tileRaw[centre];
    float currentD = tileRawd[centre];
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
            // deferred1_b: t = clamp(texel + (x, y), 0, size - 1); the tile holds the same texel.
            int t = centre + y * TILE + x;
            float d = tileRawd[t];
            if (d < 0.0)
            {
                continue;
            }
            float4 c = tileRaw[t];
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
            float landD = length(land.xyz / land.w);
            // Not where the march went on past the land and found its cloud beyond it, or none.
            if (!(cloudMarchPastLand(texel, sceneDepth, 0.005) && (!cloudHasDistance(currentD) || currentD > landD)))
            {
                resultD = min(resultD, landD);
            }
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
