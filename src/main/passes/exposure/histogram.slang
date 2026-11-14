// Auto-exposure, first half: a histogram of the picture's brightness, in stops, weighted by the metering.
// bins holds two numbers a bin: the weight that fell in it, and the sum of its samples' brightness times weight.
// Both are whole numbers, so every build of this pass (with or without subgroups, in Slang or GLSL) gives the very
// same bins. resolve.slang turns them into the exposure. ExposurePass.java zeroes bins before each run.
import common.frame;
import common.color;

[[vk::binding(1, 0)]] Sampler2D source;
[[vk::binding(2, 0)]] RWStructuredBuffer<uint> bins;

struct Push
{
    int block; // a thread meters block x block pixels: 4, or 8 for a very large picture
};
[[vk::push_constant]] Push push;

// The histogram: log2 luminance from LOG_LOW to LOG_LOW + BINS / 2, half a stop a bin. resolve.slang has the same.
static const int BINS = 36;
static const float LOG_LOW = -14.0;
// Fixed point: a weight of 1 is WEIGHT_ONE; a sample's brightness is offset by EV_OFFSET so it is never negative
// (the darkest sample is log2(1e-6), about -19.9). resolve.slang has the same two numbers.
static const float WEIGHT_ONE = 256.0;
static const float EV_OFFSET = 20.0;

groupshared uint local[2 * BINS];

[shader("compute")]
[numthreads(16, 16, 1)]
void histogram(uint3 id : SV_DispatchThreadID, uint index : SV_GroupIndex)
{
    if (index < uint(2 * BINS))
    {
        local[index] = 0u;
    }
    GroupMemoryBarrierWithGroupSync();

    float2 size = frame.viewSize.xy;
    float2 corner = float2(id.xy) * float(push.block);
    bool inside = corner.x < size.x && corner.y < size.y;
    uint bin = 0u;
    uint wFixed = 0u;
    uint sFixed = 0u;
    if (inside)
    {
        // Four taps, each at the middle of a quarter of the block, where four texels meet: their mean.
        float quarter = float(push.block) * 0.25;
        float3 colour = source.SampleLevel((corner + float2(quarter, quarter)) * frame.viewSize.zw, 0.0).rgb
            + source.SampleLevel((corner + float2(3.0 * quarter, quarter)) * frame.viewSize.zw, 0.0).rgb
            + source.SampleLevel((corner + float2(quarter, 3.0 * quarter)) * frame.viewSize.zw, 0.0).rgb
            + source.SampleLevel((corner + float2(3.0 * quarter, 3.0 * quarter)) * frame.viewSize.zw, 0.0).rgb;
        float luma = luminance(colour) * 0.25;
        // A block with a pixel that is not a number is left out, as if it were not on the screen.
        if (!isnan(luma) && !isinf(luma))
        {
            // The metering, as the pack's composite7 had it. exposureMix.w: 0 the whole picture alike, 1 weighted
            // to the centre, 2 a spot in the middle.
            float2 uv = (corner + 2.0 * quarter) * frame.viewSize.zw;
            float aspect = size.x / max(size.y, 1.0);
            float2 off = (uv - 0.5) * float2(aspect, 1.0);
            float centre = 1.0 - smoothstep(0.0, 0.9, length(off));
            float spot = 1.0 - smoothstep(0.08, 0.22, length(off));
            float w = frame.exposureMix.w < 0.5 ? 1.0 : frame.exposureMix.w < 1.5 ? 0.15 + centre : 0.002 + spot;
            float ev = log2(max(luma, 1e-6));
            bin = uint(clamp(int((ev - LOG_LOW) * 2.0), 0, BINS - 1));
            wFixed = uint(round(w * WEIGHT_ONE));
            // The sun and glowing blocks are far brighter than anything they light: capped, they do not darken the
            // whole picture even when they are many.
            sFixed = uint(round((min(ev, 2.0) + EV_OFFSET) * float(wFixed)));
        }
    }

    if (wFixed != 0u)
    {
#if defined(AG_SUBGROUP)
        // Threads of one subgroup that hit the same bin add up among themselves first, and only one of them
        // touches the shared counters.
        bool done = false;
        while (!done)
        {
            uint first = WaveReadLaneFirst(bin);
            if (bin == first)
            {
                uint wSum = WaveActiveSum(wFixed);
                uint sSum = WaveActiveSum(sFixed);
                if (WaveIsFirstLane())
                {
                    InterlockedAdd(local[2u * bin], wSum);
                    InterlockedAdd(local[2u * bin + 1u], sSum);
                }
                done = true;
            }
        }
#else
        InterlockedAdd(local[2u * bin], wFixed);
        InterlockedAdd(local[2u * bin + 1u], sFixed);
#endif
    }
    GroupMemoryBarrierWithGroupSync();

    if (index < uint(2 * BINS) && local[index] != 0u)
    {
        InterlockedAdd(bins[index], local[index]);
    }
}
