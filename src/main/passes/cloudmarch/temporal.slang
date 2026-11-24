// Cumulus at low resolution, built up over frames: the helpers the march and the history share. Copied line for
// line from the built-in pack's lib/clouds/temporal.glsl (each function names its original); that file names this
// copy. CloudMarchDeviceTest runs the pack's GLSL against this pass and wants the same bits.
module temporal;

import cloudmarch.frame;

// Cloud Resolution (the pack's CLOUD_RESOLUTION): 1 a quarter of the screen each way, 2 a half, 3 all of it.
[[vk::constant_id(0)]] public const int RESOLUTION = 2;

// The block of the screen's pixels a low-resolution texel covers, each way (CLOUD_STEP in lib/settings.glsl). A
// function: Slang takes no specialisation constant in a static constant's value.
public int cloudStep()
{
    return RESOLUTION == 1 ? 4 : (RESOLUTION == 3 ? 1 : 2);
}

// temporal.glsl CLOUD_BAYER: the order the pixels of a block are marched in, one a frame (a 4 x 4 Bayer pattern,
// whose first four steps, halved, are the 2 x 2 one).
public static const int2 CLOUD_BAYER[16] = { int2(0, 0), int2(2, 2), int2(2, 0), int2(0, 2), int2(1, 1), int2(3, 3),
    int2(3, 1), int2(1, 3), int2(1, 0), int2(3, 2), int2(3, 0), int2(1, 2), int2(0, 1), int2(2, 3), int2(2, 1),
    int2(0, 3) };

// temporal.glsl CLOUD_HISTORY_WEIGHT: how much of this frame's march goes into the history.
public float cloudHistoryWeight()
{
    return RESOLUTION == 1 ? 0.07 : 0.12;
}

// temporal.glsl cloudScreenSize(): the screen (the level, under Render Scale) in pixels.
public float2 cloudScreenSize()
{
    return float2(frame.viewWidth, frame.viewHeight);
}

// temporal.glsl cloudJitterPixel(): the pixel a low-resolution texel marches this frame.
public int2 cloudJitterPixel(int2 lowTexel)
{
    int2 o;
    if (RESOLUTION == 1)
    {
        o = CLOUD_BAYER[frame.frameCounter & 15];
    }
    else if (RESOLUTION == 2)
    {
        o = CLOUD_BAYER[frame.frameCounter & 3] / 2;
    }
    else
    {
        o = int2(0);
    }
    return min(lowTexel * cloudStep() + o, int2(cloudScreenSize()) - 1);
}

// temporal.glsl cloudJitterOffset(): where in that pixel the ray goes through, from its corner.
public float2 cloudJitterOffset()
{
    if (RESOLUTION == 3)
    {
        return float2(0.5) + (float2(CLOUD_BAYER[frame.frameCounter & 3] / 2) - 0.5) * 0.5;
    }
    return float2(0.5);
}

// temporal.glsl cloudLowUv(): the screen position (0 to 1) of the middle of a low-resolution texel's block.
public float2 cloudLowUv(int2 lowTexel)
{
    return (float2(lowTexel) + 0.5) * float(cloudStep()) / cloudScreenSize();
}

// temporal.glsl cloudLowCoord(): where a screen position falls among the low-resolution texels.
public float2 cloudLowCoord(float2 uv)
{
    return uv * cloudScreenSize() / float(cloudStep()) - 0.5;
}

// temporal.glsl cloudHasDistance(): whether a distance is a cloud's (not none, not covered, not never written).
public bool cloudHasDistance(float d)
{
    return d > 0.0 && d < 1e5;
}

// temporal.glsl cloudPreviousUv(): the screen position (0 to 1) a world point had last frame; (-1, -1) if it was
// behind the eye.
public float2 cloudPreviousUv(float3 worldPos)
{
    float4 clip = mul(frame.gbufferPreviousProjection,
        mul(frame.gbufferPreviousModelView, float4(worldPos - frame.previousCameraPosition, 1.0)));
    return clip.w > 0.0 ? clip.xy / clip.w * 0.5 + 0.5 : float2(-1.0);
}
