// The ground the clouds part round, as they read it: copied line for line from the built-in pack's
// lib/clouds/ground.glsl (each function names its original), which names this copy.
import cloudmarch.frame;
import cloudmarch.inputs;

// ground.glsl CLOUD_GROUND_SIZE, CLOUD_GROUND_CELL, CLOUD_GROUND_HALF
static const float CLOUD_GROUND_SIZE = 128.0;
static const float CLOUD_GROUND_CELL = 4.0;
static const float CLOUD_GROUND_HALF = CLOUD_GROUND_SIZE * CLOUD_GROUND_CELL * 0.5;

// ground.glsl cloudGroundSmooth()
float cloudGroundSmooth(float2 xz)
{
    float2 q = xz / CLOUD_GROUND_CELL - 0.5;
    int2 b = int2(floor(q));
    float2 f = q - float2(b);
    int m = int(CLOUD_GROUND_SIZE) - 1;
    float a = ground.Load(int3(b & m, 0)).r;
    float c = ground.Load(int3((b + int2(1, 0)) & m, 0)).r;
    float d = ground.Load(int3((b + int2(0, 1)) & m, 0)).r;
    float e = ground.Load(int3((b + int2(1, 1)) & m, 0)).r;
    return lerp(lerp(a, c, f.x), lerp(d, e, f.x), f.y);
}

// ground.glsl cloudWrap()
float cloudWrap(float3 worldPos, float ragged)
{
    if (frame.agCloudWrap.x <= 0.0)
    {
        return 1.0;
    }
    float r = 4.0 + 8.0 * frame.agCloudWrap.x;
    float reach = CLOUD_GROUND_HALF - r - 2.0;
    float2 rel = worldPos.xz - frame.cameraPosition.xz;
    float out_ = max(abs(rel.x), abs(rel.y));
    if (out_ > reach)
    {
        return 1.0;
    }
    float h = cloudGroundSmooth(worldPos.xz) + ragged;
    float keep = smoothstep(-2.0, 8.0 + 8.0 * frame.agCloudWrap.x, worldPos.y - h);
    return lerp(1.0, keep, 1.0 - smoothstep(reach - 20.0, reach, out_));
}
