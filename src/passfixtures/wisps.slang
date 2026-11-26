// For the tests only: the native march's cumulusDensity evaluated at a fixed grid of world points, one per texel,
// for CloudMarchDeviceTest's wispsFadeWithStepSize. The base build reads today's src/main/passes/cloudmarch/cumulus.slang;
// the "massive" build (AG_MASSIVE) the copy from before the wisps (cumulus-massive.slang), so the two can be compared.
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
    // Across the sky in x, 29 blocks a texel; up through the layer in steps of 5 blocks, 16 to a band of rows; each
    // band 211 blocks further along z.
    float3 at = float3(float(p.x) * 29.0 - 1800.0, cloudAltitude() + 1.0 + float(p.y % 16) * 5.0,
        float(p.y / 16) * 211.0 + float(p.x) * 7.0);
    densities[p] = cumulusDensity(at, push.detail, push.grains * cumulusGrain() + push.blocks);
}
