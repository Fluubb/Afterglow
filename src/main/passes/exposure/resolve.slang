// Auto-exposure, second half: from the histogram to the exposure, eased from the frame before.
// exposure is the pack's one-texel output image, never cleared: r is the exposure, g the log2 of the scene's
// brightness the eye has adapted to (the pack's final.fsh reads both). r of 0 means "no exposure yet".
// Carried over from the pack's program/composite7.glsl, which this pass replaced.
import common.frame;
import common.color;

[[vk::binding(1, 0)]] StructuredBuffer<uint> bins;
[[vk::binding(2, 0)]] [[vk::image_format("rgba16f")]] RWTexture2D<float4> exposure;

// 0 the overworld, 1 the Nether, 2 the End.
[[vk::constant_id(0)]] const int DIMENSION = 0;

// The same numbers as histogram.slang.
static const int BINS = 36;
static const float WEIGHT_ONE = 256.0;
static const float EV_OFFSET = 20.0;
// The darkest and the brightest of the picture are left out of the mean: black corners and the sun do not move it.
static const float SKIP_DARK = 0.08;
static const float SKIP_BRIGHT = 0.04;

[shader("compute")]
[numthreads(1, 1, 1)]
void resolve(uint3 id : SV_DispatchThreadID)
{
    float weights[BINS];
    float sums[BINS];
    float total = 0.0;
    for (int i = 0; i < BINS; i++)
    {
        float w = float(bins[2 * i]);
        weights[i] = w / WEIGHT_ONE;
        sums[i] = (float(bins[2 * i + 1]) - EV_OFFSET * w) / WEIGHT_ONE;
        total += weights[i];
    }

    // The weighted mean of the log over the bins between the two cuts, taking the part of each bin that lies between.
    float low = total * SKIP_DARK;
    float high = total * (1.0 - SKIP_BRIGHT);
    float seen = 0.0;
    float sum = 0.0;
    float weight = 0.0;
    for (int i = 0; i < BINS; i++)
    {
        float inside = clamp(min(seen + weights[i], high) - max(seen, low), 0.0, weights[i]);
        if (weights[i] > 0.0)
        {
            sum += sums[i] / weights[i] * inside;
        }
        weight += inside;
        seen += weights[i];
    }
    float scene = weight > 0.0 ? sum / weight : log2(0.09);

    // Only part of the way to the key (exposureMix.x): a dark place stays darker than a bright one, as it looks to
    // the eye, and nights and caves are not lifted into grey. exposureMix.z is how far it may brighten, in stops;
    // exposureDarken how far it may darken. The Nether and the End are dark all over and may be lifted more.
    float most = DIMENSION != 0 ? frame.exposureMix.z + 0.6 : frame.exposureMix.z;
    float targetEv = clamp(frame.exposureMix.x * (log2(0.09) - scene), -frame.exposureDarken, most);
    if (DIMENSION == 0)
    {
        // A golden hour with the sun up is seen a little brighter than the meter would make it, as the eye takes it:
        // the bright low sun and its glow in view would otherwise stop the warm land down into murk.
        targetEv += 0.4 * goldenHour(frame.sunHeight, frame.twilight) * smoothstep(0.0, 0.05, frame.sunHeight);
    }

    float2 previous = exposure[int2(0, 0)].rg;
    float ev = targetEv;
    float adapted = scene;
    if (previous.r > 0.0 && !isinf(previous.r) && !isnan(previous.g) && !isinf(previous.g))
    {
        // Eyes adjust to the dark more slowly than to the light; exposureMix.y speeds both up or slows them down.
        float previousEv = log2(previous.r);
        float rate = (targetEv > previousEv ? 1.2 : 2.5) * frame.exposureMix.y;
        float step = 1.0 - exp(-frame.frameTime * rate);
        ev = lerp(previousEv, targetEv, step);
        adapted = lerp(previous.g, scene, step);
    }
    if (isnan(ev) || isinf(ev) || isnan(adapted) || isinf(adapted))
    {
        // Nothing sound to go on: start again next frame rather than keep a broken number for ever.
        exposure[int2(0, 0)] = float4(0.0, 0.0, 0.0, 1.0);
        return;
    }
    exposure[int2(0, 0)] = float4(exp2(ev), adapted, 0.0, 1.0);
}
