// For the tests only: the native march's cumulusDensity evaluated at a fixed grid of world points, one per texel,
// for CloudMarchDeviceTest's wispsFadeWithStepSize. The base build reads today's src/main/passes/cloudmarch/cumulus.slang;
// the "massive" build (AG_MASSIVE) the copy from before the wisps (cumulus-massive.slang), so the two can be compared.
// The base build can also read the field as it will be some seconds later, or as it is now that far upwind, to pin
// which way cumulusUpwind() points, read on a finer grid, or give what the light's reads toward the sun see.
import cloudmarch.frame;
import cloudmarch.inputs;
import cloudmarch.clouds;
#if AG_MASSIVE
import "cumulus-massive";
#else
import cloudmarch.cumulus;
#endif

[[vk::binding(1, 0)]] [[vk::image_format("r32f")]] RWTexture2D<float> densities;

struct Push
{
    // The reads' spacing: grains * cumulusGrain() + blocks.
    float grains;
    float blocks;
    // cumulusDensity's detail.
    float detail;
    // For the wind's sign: seconds of wind added (the field as it will be that much later) ...
    float later;
    // ... and, when 1, the field as it is now, read instead that far along cumulusUpwind() (the base build only).
    float upwind;
    // The grid's spacing across the sky (x and z), as a multiple of the usual 29 and 7 blocks a texel: 0.0625 lays
    // each row of points under 2 blocks apart, for the density's continuity.
    float zoom;
    // When 1, the density the light's reads toward the sun see instead (cumulusLightDensity; the base build only).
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
#if !AG_MASSIVE
    if (push.upwind > 0.5)
    {
        frameWind = now;
        at += cumulusUpwind() * carried;
    }
#endif
    float stepSize = push.grains * cumulusGrain() + push.blocks;
#if !AG_MASSIVE
    if (push.light > 0.5)
    {
        densities[p] = cumulusLightDensity(at, push.detail, stepSize);
        return;
    }
#endif
    densities[p] = cumulusDensity(at, push.detail, stepSize);
}
