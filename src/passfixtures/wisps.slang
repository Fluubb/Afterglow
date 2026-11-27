// For the tests only: the native march's cumulusDensity evaluated at a fixed grid of world points, one per texel,
// for CloudMarchDeviceTest's wispsFadeWithStepSize. It can also read the field as it will be some seconds later, or as
// it is now that far upwind, to pin which way the fray's and the wear's upwind read points, read on a finer grid, or
// give what the light's reads toward the sun see.
import cloudmarch.frame;
import cloudmarch.inputs;
import cloudmarch.clouds;
import cloudmarch.cumulus;

[[vk::binding(1, 0)]] [[vk::image_format("r32f")]] RWTexture2D<float> densities;

struct Push
{
    // The reads' spacing: billows * cumulusFeature() + blocks.
    float billows;
    float blocks;
    // cumulusDensity's detail.
    float detail;
    // For the wind's sign: seconds of wind added (the field as it will be that much later) ...
    float later;
    // ... and, when 1, the field as it is now, read instead that far upwind (along the wind's growth, as the fray's
    // and the wear's upwind read in cumulusBody); when 2, that far back against the Wind Direction option's heading.
    float upwind;
    // The grid's spacing across the sky (x and z), as a multiple of the usual 29 and 7 blocks a texel: 0.015625 lays
    // each row of points under half a block apart, for the density's continuity.
    float zoom;
    // When 1, the density the light's reads toward the sun see instead (cumulusLightDensity).
    float light;
};
[[vk::push_constant]] Push push;

[shader("compute")]
[numthreads(8, 8, 1)]
void density(uint3 id : SV_DispatchThreadID)
{
    uint width;
    uint height;
    densities.GetDimensions(width, height);
    int2 p = int2(id.xy);
    if (p.x >= int(width) || p.y >= int(height))
    {
        return;
    }
    cloudFrameStart();
    float2 now = frameWind;
    frameWind = now * ((cloudTime() + push.later) / cloudTime());
    float carried = length(frameWind - now);
    // Across the sky in x, 29 blocks a texel (times zoom); up through the layer in steps of 5 blocks, 16 to a band of
    // rows; each band 211 blocks further along z.
    float3 at = float3(float(p.x) * 29.0 * push.zoom - 1800.0, cloudAltitude() + 1.0 + float(p.y % 16) * 5.0,
        float(p.y / 16) * 211.0 + float(p.x) * 7.0 * push.zoom);
    if (push.upwind > 1.5)
    {
        frameWind = now;
        float2 heading = cumulusWindAxes();
        at -= float3(heading.x, 0.0, heading.y) * carried;
    }
    else if (push.upwind > 0.5)
    {
        frameWind = now;
        float2 heading = normalize(now + float2(1e-4, 0.0));
        at += float3(heading.x, 0.0, heading.y) * carried;
    }
    float stepSize = push.billows * cumulusFeature() + push.blocks;
    if (push.light > 0.5)
    {
        densities[p] = cumulusLightDensity(at, push.detail, stepSize);
        return;
    }
    densities[p] = cumulusDensity(at, push.detail, stepSize);
}
