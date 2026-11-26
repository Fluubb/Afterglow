// The low cloud on the mountain slopes: copied line for line from the built-in pack's lib/clouds/mountain.glsl (each
// function names its original), which names this copy. CloudMarchDeviceTest runs the pack's GLSL against it.
import cloudmarch.frame;
import cloudmarch.inputs;
import cloudmarch.clouds;
import cloudmarch.ground;
import cloudmarch.cumulus;
import cloudmarch.march;

// mountain.glsl mountainGroundHeld()
float mountainGroundHeld(float2 xz)
{
    float2 q = xz / CLOUD_GROUND_CELL - 0.5;
    int2 b = int2(floor(q));
    float2 f = q - float2(b);
    int m = int(CLOUD_GROUND_SIZE) - 1;
    float a = held.Load(int3(b & m, 0)).r;
    float c = held.Load(int3((b + int2(1, 0)) & m, 0)).r;
    float d = held.Load(int3((b + int2(0, 1)) & m, 0)).r;
    float e = held.Load(int3((b + int2(1, 1)) & m, 0)).r;
    if (min(min(a, c), min(d, e)) < -100.0)
    {
        return -1e4;
    }
    return lerp(lerp(a, c, f.x), lerp(d, e, f.x), f.y);
}

// mountain.glsl mountainLevel()
float mountainLevel()
{
    return cloudAltitude() - 80.0 + 40.0 * (mountainDayHash(7.0) - 0.5);
}

// mountain.glsl mountainSteepness()
float mountainSteepness(float2 xz, float centre)
{
    float span = 2.0 * CLOUD_GROUND_CELL;
    float e = mountainGroundHeld(xz + float2(span, 0.0));
    float w = mountainGroundHeld(xz - float2(span, 0.0));
    float n = mountainGroundHeld(xz + float2(0.0, span));
    float s = mountainGroundHeld(xz - float2(0.0, span));
    e = e < -100.0 ? centre : e;
    w = w < -100.0 ? centre : w;
    n = n < -100.0 ? centre : n;
    s = s < -100.0 ? centre : s;
    return length(float2(e - w, n - s)) / (2.0 * span);
}

// mountain.glsl mountainShape()
float mountainShape(float3 worldPos, float groundHeight, float steep)
{
    float strength = frame.agMountain.x * mountainMorning() * (1.0 - frame.rainStrength);
    if (strength <= 0.0)
    {
        return 0.0;
    }
    float level = mountainLevel();
    float y = worldPos.y;
    float layer = lerp(0.35, 1.0, 1.0 - smoothstep(6.0, 30.0, abs(y - level)))
        * smoothstep(cloudAltitude() - 150.0, cloudAltitude() - 120.0, y) * (1.0 - smoothstep(cloudAltitude() - 30.0, cloudAltitude() - 10.0, y));
    float above = y - groundHeight;
    float cling = smoothstep(5.0, 11.0, above) * (1.0 - smoothstep(20.0, 34.0, above)) * smoothstep(0.25, 0.7, steep);
    return layer * cling * strength;
}

// mountain.glsl mountainStreaks()
float mountainStreaks(float3 worldPos)
{
    float y = worldPos.y;
    float a = radians(frame.agClouds.z);
    float2 along = float2(cos(a), sin(a));
    float2 xz = worldPos.xz + cloudWind();
    float3 c = float3(dot(xz, along) * 0.25, (y + 0.3 * cumulusTime()) * 2.5, dot(xz, float2(-along.y, along.x)))
        / (32.0 * frame.agCumulus.x);
    return smoothstep(0.46, 0.64, cumulusBaseAt(c));
}

// mountain.glsl mountainStep()
void mountainStep(float3 viewDir, float3 p, float t, float groundHeight, float steep, float fade, float ds,
                  inout float T, inout float3 color, inout float distSum, inout bool possible)
{
    float shape = mountainShape(p, groundHeight, steep) * fade;
    if (shape <= 0.0)
    {
        return;
    }
    possible = true;
    float density = shape * mountainStreaks(p);
    if (density > 0.0)
    {
        float stepT = exp(-0.15 * density * ds);
        float3 S = cloudLightThrough(viewDir, p, density, 0.15 * density * 6.0);
        color += T * S * (1.0 - stepT);
        distSum += t * T * (1.0 - stepT);
        T *= stepT;
    }
}

// mountain.glsl marchMountainClouds()
float4 marchMountainClouds(float3 viewDir, float3 dir, float sceneDistance, out float distance, out bool marched)
{
    distance = 1e6;
    marched = false;
    if (frame.agMountain.x <= 0.0 || frame.rainStrength >= 1.0 || mountainMorning() <= 0.0)
    {
        return float4(0.0);
    }
    float jitter = cloudDither();
    float T = 1.0;
    float3 color = float3(0.0);
    float distSum = 0.0;
    float reach = CLOUD_GROUND_HALF - 4.0;
    float mapEnd = reach / max(max(abs(dir.x), abs(dir.z)), 1e-4);
    float lo = cloudAltitude() - 150.0 - frame.cameraPosition.y;
    float hi = cloudAltitude() - 10.0 - frame.cameraPosition.y;
    float enter = 0.0;
    float leave = 1e9;
    if (abs(dir.y) > 1e-4)
    {
        float a = lo / dir.y;
        float b = hi / dir.y;
        enter = max(min(a, b), 0.0);
        leave = max(a, b);
    }
    else if (lo > 0.0 || hi < 0.0)
    {
        leave = -1.0;
    }
    leave = min(min(leave, sceneDistance), mapEnd);
    if (sceneDistance < 1e8)
    {
        enter = max(enter, sceneDistance - 80.0);
    }
    if (leave > enter)
    {
        float ds = (leave - enter) / 10.0;
        for (int i = 0; i < 10; i++)
        {
            float t = enter + (float(i) + jitter) * ds;
            float3 p = frame.cameraPosition + dir * t;
            float2 rel = p.xz - frame.cameraPosition.xz;
            float inMap = 1.0 - smoothstep(reach - 24.0, reach, max(abs(rel.x), abs(rel.y)));
            float heldHeight = mountainGroundHeld(p.xz);
            float far = smoothstep(48.0, 112.0, t);
            if (heldHeight > -100.0 && far > 0.0)
            {
                mountainStep(viewDir, p, t, heldHeight, mountainSteepness(p.xz, heldHeight), inMap * far, ds, T, color,
                    distSum, marched);
            }
        }
    }
    float alpha = 1.0 - T;
    if (alpha <= 0.0)
    {
        return float4(0.0);
    }
    distance = distSum / max(alpha, 1e-4);
    float3 seen = cloudHaze(color * frame.agCloudTint.xyz, alpha, viewDir, distance);
    seen = lerp(color * frame.agCloudTint.xyz, seen, smoothstep(150.0, 600.0, distance));
    return float4(seen, alpha);
}
