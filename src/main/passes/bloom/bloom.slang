// Bloom: the picture blurred through a chain of ever smaller images and summed back up.
//   downsample  level 0 reads the picture (colortex0), each next level the one before; run once a level.
//   upsample    from the smallest level up, each level takes the blurred one below it; the last run writes the
//               pack's output image (level -1).
// BloomPass.java records the runs and binds source and target for each.
import common.frame;
import common.color;

[[vk::binding(1, 0)]] Sampler2D source;
[[vk::binding(2, 0)]] [[vk::image_format("rgba16f")]] RWTexture2D<float4> target;

struct Push
{
    int2 sourceSize;
    int2 targetSize;
    int level; // which level target is; -1 for the output image
};
[[vk::push_constant]] Push push;

// How many levels the chain has: 4, 5 or 6 (the pack's BLOOM_LEVELS).
[[vk::constant_id(0)]] const int LEVELS = 6;

float3 tap(float2 uv)
{
    return finiteOr0(source.SampleLevel(uv, 0.0).rgb);
}

// A box's share of the sum. On level 0 a bright box counts for less (the Karis average), so one glaring pixel
// does not flicker as a whole blob of bloom.
float boxWeight(float3 box, float share, bool first)
{
    return first ? share / (1.0 + luminance(box)) : share;
}

[shader("compute")]
[numthreads(8, 8, 1)]
void downsample(uint3 id : SV_DispatchThreadID)
{
    int2 p = int2(id.xy);
    if (p.x >= push.targetSize.x || p.y >= push.targetSize.y || push.level >= LEVELS)
    {
        return;
    }
    float2 texel = 1.0 / float2(push.sourceSize);
    float2 uv = (float2(p) + 0.5) / float2(push.targetSize);

    // Thirteen taps: a 2x2 box in the middle and four more around it, each tap already the mean of four texels.
    float3 a = tap(uv + texel * float2(-2.0, -2.0));
    float3 b = tap(uv + texel * float2(0.0, -2.0));
    float3 c = tap(uv + texel * float2(2.0, -2.0));
    float3 d = tap(uv + texel * float2(-2.0, 0.0));
    float3 e = tap(uv);
    float3 f = tap(uv + texel * float2(2.0, 0.0));
    float3 g = tap(uv + texel * float2(-2.0, 2.0));
    float3 h = tap(uv + texel * float2(0.0, 2.0));
    float3 i = tap(uv + texel * float2(2.0, 2.0));
    float3 j = tap(uv + texel * float2(-1.0, -1.0));
    float3 k = tap(uv + texel * float2(1.0, -1.0));
    float3 l = tap(uv + texel * float2(-1.0, 1.0));
    float3 m = tap(uv + texel * float2(1.0, 1.0));

    bool first = push.level == 0;
    float3 centre = (j + k + l + m) * 0.25;
    float3 topLeft = (a + b + d + e) * 0.25;
    float3 topRight = (b + c + e + f) * 0.25;
    float3 bottomLeft = (d + e + g + h) * 0.25;
    float3 bottomRight = (e + f + h + i) * 0.25;
    float wc = boxWeight(centre, 0.5, first);
    float w0 = boxWeight(topLeft, 0.125, first);
    float w1 = boxWeight(topRight, 0.125, first);
    float w2 = boxWeight(bottomLeft, 0.125, first);
    float w3 = boxWeight(bottomRight, 0.125, first);
    float3 result = (centre * wc + topLeft * w0 + topRight * w1 + bottomLeft * w2 + bottomRight * w3)
        / (wc + w0 + w1 + w2 + w3);
    if (first)
    {
        // Only what is bright blooms. The same threshold the pack's composite5.fsh had.
        result *= smoothstep(0.6, 2.0, luminance(result));
    }
    target[p] = float4(result, 1.0);
}

// The weight a level's blur has against the level above it: 1 / (level + 2), as the pack's composite5.fsh weighted
// its mips by 1 / (i + 1). total is the sum of all the weights down the chain, to bring the sum back to a mean.
float levelWeightTotal()
{
    float total = 1.0;
    float weight = 1.0;
    for (int n = 1; n < LEVELS; n++)
    {
        weight /= float(n + 1);
        total += weight;
    }
    return total;
}

[shader("compute")]
[numthreads(8, 8, 1)]
void upsample(uint3 id : SV_DispatchThreadID)
{
    int2 p = int2(id.xy);
    if (p.x >= push.targetSize.x || p.y >= push.targetSize.y)
    {
        return;
    }
    float2 texel = 1.0 / float2(push.sourceSize);
    float2 uv = (float2(p) + 0.5) / float2(push.targetSize);

    // A 3x3 tent of the smaller image.
    float3 sum = tap(uv) * 4.0;
    sum += (tap(uv + texel * float2(-1.0, 0.0)) + tap(uv + texel * float2(1.0, 0.0))
        + tap(uv + texel * float2(0.0, -1.0)) + tap(uv + texel * float2(0.0, 1.0))) * 2.0;
    sum += tap(uv + texel * float2(-1.0, -1.0)) + tap(uv + texel * float2(1.0, -1.0))
        + tap(uv + texel * float2(-1.0, 1.0)) + tap(uv + texel * float2(1.0, 1.0));
    sum /= 16.0;

    if (push.level < 0)
    {
        // The output image keeps last frame's bloom: it is replaced, not added to.
        target[p] = float4(sum / levelWeightTotal(), 1.0);
    }
    else
    {
        target[p] = float4(finiteOr0(target[p].rgb) + sum / float(push.level + 2), 1.0);
    }
}
