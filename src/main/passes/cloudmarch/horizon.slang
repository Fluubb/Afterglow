// The far surface the ground is carried on to beyond the loaded world, as the march uses it: copied line for line
// from the built-in pack's lib/horizon.glsl (each function names its original), which names this copy.
// CloudMarchDeviceTest runs the pack's GLSL against it.

import cloudmarch.frame;
import cloudmarch.sky;
import cloudmarch.fog;

// The pack's HORIZON (Far Horizon on, in the overworld, where the march runs): the far surface is there.
[[vk::constant_id(3)]] const bool HORIZON = true;

// horizon.glsl HORIZON_RADIUS, HORIZON_SEA
static const float HORIZON_RADIUS = 60000.0;
static const float HORIZON_SEA = 63.0;

// horizon.glsl horizonLevel()
float horizonLevel()
{
    return min(HORIZON_SEA, frame.cameraPosition.y - 4.0);
}

// horizon.glsl horizonHit()
float horizonHit(float eyeY, float dirY, float level)
{
    float b = (HORIZON_RADIUS + eyeY) * dirY;
    float c = (eyeY - level) * (eyeY + level + 2.0 * HORIZON_RADIUS);
    float disc = b * b - c;
    if (dirY >= 0.0 || disc < 0.0)
    {
        return -1.0;
    }
    return c / (sqrt(disc) - b);
}

// horizon.glsl horizonCover()
float horizonCover(float3 worldDir)
{
    float level = horizonLevel();
    float c = (frame.cameraPosition.y - level) * (frame.cameraPosition.y + level + 2.0 * HORIZON_RADIUS);
    float edge = -sqrt(c) / (HORIZON_RADIUS + frame.cameraPosition.y);
    return 1.0 - smoothstep(edge - 0.002, edge + 0.002, worldDir.y);
}

// horizon.glsl horizonColor()
float3 horizonColor(float3 viewDir, float3 worldDir, float3 haze)
{
    float cover = horizonCover(worldDir);
    if (cover <= 0.0)
    {
        return haze;
    }
    float level = horizonLevel();
    float t = horizonHit(frame.cameraPosition.y, worldDir.y, level);
    if (t < 0.0)
    {
        t = sqrt((frame.cameraPosition.y - level) * (frame.cameraPosition.y + level + 2.0 * HORIZON_RADIUS));
    }
    float a = frame.agFogDensity.x <= 0.0 ? 0.94 : fogAmountWorld(viewDir * t, worldDir * t, t);
    float3 ground = (skyAmbient() + airSunlight() * max(sunHeight(), 0.0)) * float3(0.05, 0.075, 0.085);
    return lerp(haze, lerp(ground, haze, min(a, 0.94)), cover);
}
