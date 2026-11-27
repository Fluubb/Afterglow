// Cumulus clouds, as the low-resolution march reads them (from the noise volume): copied line for line from the
// built-in pack's lib/clouds/cumulus.glsl (each function names its original), which names this copy.
// CloudMarchDeviceTest runs the pack's GLSL against it.
import cloudmarch.frame;
import cloudmarch.inputs;
import cloudmarch.clouds;
import cloudmarch.ground;

// Cloud Quality (the pack's CLOUD_QUALITY): 1 low, 2 medium, 3 high, 4 ultra.
[[vk::constant_id(1)]] const int QUALITY = 2;
// Cumulus Distance (the pack's CUMULUS_DISTANCE), in blocks.
[[vk::constant_id(2)]] const int DISTANCE = 4000;

// cumulus.glsl CUMULUS_FAR: how far out Cumulus clouds are drawn, in blocks.
float cumulusFar()
{
    return float(DISTANCE);
}

// cumulus.glsl CUMULUS_BILLOW_OCTAVES: how many sizes of billows grow on the billows' edges.
int cumulusBillowOctaves()
{
    return QUALITY <= 2 ? 0 : 3;
}

// cumulus.glsl cumulusBody()
float cumulusBody()
{
    return 144.0 * frame.agCumulus.x;
}

// cumulus.glsl cumulusGrain()
float cumulusGrain()
{
    return 80.0 * frame.agCumulus.x;
}

// cumulus.glsl cumulusTime()
float cumulusTime()
{
    return cloudTime() * frame.agCumulus.w * (1.0 + frame.rainStrength + 2.0 * frame.thunderStrength);
}

// cumulus.glsl cumulusField()
float3 cumulusField(float2 xz)
{
    float4 n = noise2d.SampleLevel((xz + cloudWind()) / (32000.0 * frame.agCumulus.x), 0.0);
    float t = 1.0 - 0.45 * frame.agCumulus.y;
    return float3(smoothstep(t - 0.12, t + 0.12, n.r), n.g - 0.5, n.b);
}

// cumulus.glsl mountainDayHash()
float mountainDayHash(float salt)
{
    float day = float(frame.worldDay) + (frame.worldTime >= 6000 ? 1.0 : 0.0);
    return frac(sin(day * 91.345 + salt) * 47453.5453);
}

// cumulus.glsl mountainMorning()
float mountainMorning()
{
    float t = float(frame.worldTime);
    float hour = t < 11000.0 ? 1.0 - smoothstep(1000.0, 4500.0, t)
                             : 0.6 * smoothstep(11000.0, 14000.0, t) + 0.4 * smoothstep(15000.0, 19000.0, t);
    float day = 0.45 + 0.55 * mountainDayHash(0.0);
    return hour * clamp(day + 0.6 * frame.wetness, 0.0, 1.0);
}

// cumulus.glsl mountainAfternoon()
float mountainAfternoon()
{
    float t = float(frame.worldTime);
    return smoothstep(5000.0, 8000.0, t) * (1.0 - smoothstep(10500.0, 12500.0, t));
}

// cumulus.glsl cumulusTowers()
float cumulusTowers(float2 xz)
{
    return clamp(cumulusField(xz).x + 0.35 * clamp(frame.agMountainRange.x, 0.0, 1.0) * mountainAfternoon(), 0.0, 1.0);
}

// cumulus.glsl cumulusTopVary()
float cumulusTopVary(float2 xz)
{
    return noise2d.SampleLevel((xz + cloudWind()) / (2250.0 * frame.agCumulus.x), 0.0).g;
}

// cumulus.glsl cumulusTopFrom()
float cumulusTopFrom(float towers, float vary)
{
    float top = lerp(56.0 * frame.agClouds.w, 190.0 * frame.agCumulus.z * (1.0 + 0.5 * frame.thunderStrength), towers);
    return top * (1.0 + 0.3 * (clamp(vary, 0.0, 1.0) - 0.5));
}

// cumulus.glsl cumulusTop()
float cumulusTop(float towers, float2 xz)
{
    return cumulusTopFrom(towers, cumulusTopVary(xz));
}

// cumulus.glsl cumulusLayerTop()
float cumulusLayerTop()
{
    return cloudAltitude() + 1.15 * max(56.0 * frame.agClouds.w, 190.0 * frame.agCumulus.z * (1.0 + 0.5 * frame.thunderStrength));
}

// cumulus.glsl cumulusHeightIn()
float cumulusHeightIn(float3 worldPos)
{
    return clamp((worldPos.y - cloudAltitude()) / cumulusTop(cumulusTowers(worldPos.xz), worldPos.xz), 0.0, 1.0);
}

// cumulus.glsl cumulusRegion()
float2 cumulusRegion(float fieldZ)
{
    float r = clamp(fieldZ, 0.0, 1.0) * 8.0;
    float k = floor(r);
    return float2(k, smoothstep(0.75, 1.0, r - k));
}

// cumulus.glsl cumulusRegionRead()
float3 cumulusRegionRead(float3 c, float k)
{
    float a = k * 2.39996;
    float s = sin(a);
    float co = cos(a);
    return float3(co * c.x - s * c.z, c.y, s * c.x + co * c.z) + frac(k * float3(0.618034, 0.414214, 0.732051)) * 8.0;
}

// cumulus.glsl cumulusRegionBlend()
float4 cumulusRegionBlend(float4 a, float4 b, float w)
{
    return clamp((lerp(a, b, w) - 0.5) * rsqrt(w * w + (1.0 - w) * (1.0 - w)) + 0.5, 0.0, 1.0);
}

// cumulus.glsl cumulusVolumeAt()
float3 cumulusVolumeAt(float3 c)
{
    return (0.5 + frac(c / 8.0) * 128.0) / 129.0;
}

// cumulus.glsl cumulusBaseAt()
float cumulusBaseAt(float3 c)
{
    return noise3d.SampleLevel(cumulusVolumeAt(c), 0.0).r;
}

// cumulus.glsl cumulusNoiseAt()
float4 cumulusNoiseAt(float3 c)
{
    return noise3d.SampleLevel(cumulusVolumeAt(c), 0.0);
}

// cumulus.glsl cumulusBase()
float cumulusBase(float3 c, float2 region)
{
    float v = cumulusBaseAt(cumulusRegionRead(c, region.x));
    if (region.y > 0.0)
    {
        v = cumulusRegionBlend(float4(v), float4(cumulusBaseAt(cumulusRegionRead(c, region.x + 1.0))), region.y).x;
    }
    return v;
}

// cumulus.glsl cumulusNoise()
float4 cumulusNoise(float3 c, float2 region)
{
    float4 v = cumulusNoiseAt(cumulusRegionRead(c, region.x));
    if (region.y > 0.0)
    {
        v = cumulusRegionBlend(v, cumulusNoiseAt(cumulusRegionRead(c, region.x + 1.0)), region.y);
    }
    return v;
}

// cumulus.glsl cumulusWindAxes()
float3 cumulusWindAxes()
{
    float a = radians(frame.agClouds.z);
    return float3(cos(a), sin(a), 0.0);
}

// cumulus.glsl cumulusUpwind()
float3 cumulusUpwind()
{
    float3 axes = cumulusWindAxes();
    return float3(axes.x, 0.0, axes.y);
}

// cumulus.glsl cumulusFibre()
float cumulusFibre(float3 q, float2 region)
{
    float3 axes = cumulusWindAxes();
    float along = q.x * axes.x + q.z * axes.y;
    float across = q.z * axes.x - q.x * axes.y;
    return cumulusNoise(float3(along * 0.33333334, q.y, across * 1.5), region).y;
}

// cumulus.glsl cumulusHash()
float cumulusHash(float n)
{
    return frac(sin(n * 12.9898 + 4.1414) * 43758.5453);
}

// cumulus.glsl cloudLightning()
float3 cloudLightning(float3 worldPos)
{
    if (frame.thunderStrength <= 0.0)
    {
        return float3(0.0);
    }
    float slot = floor(frame.frameTimeCounter / 6.0);
    if (cumulusHash(slot) >= frame.thunderStrength)
    {
        return float3(0.0);
    }
    float s = frame.frameTimeCounter - slot * 6.0 - cumulusHash(slot + 0.31) * 5.0;
    if (s < 0.0 || s > 0.3)
    {
        return float3(0.0);
    }
    float envelope = exp(-s * 20.0) + 0.7 * step(0.12, s) * exp(-(s - 0.12) * 25.0);
    float angle = cumulusHash(slot + 0.57) * 6.2832;
    float2 at = frame.cameraPosition.xz + float2(cos(angle), sin(angle)) * (200.0 + 1300.0 * cumulusHash(slot + 0.73));
    float3 flash = float3(at.x, cloudAltitude() + 30.0 + 50.0 * cumulusHash(slot + 0.91), at.y);
    return float3(0.75, 0.82, 1.0) * 6.0 * envelope * exp(-length(worldPos - flash) / 70.0);
}

// cumulus.glsl cumulusShape()
float cumulusShape(float3 worldPos, float detail, float stepSize, float wisps)
{
    float3 field = cumulusField(worldPos.xz);
    float mountain = clamp(frame.agMountainRange.x, 0.0, 1.0);
    float building = mountain * mountainAfternoon();
    float towers = clamp(field.x + 0.35 * building, 0.0, 1.0);
    float vary = cumulusTopVary(worldPos.xz);
    float h = (worldPos.y - cloudAltitude()) / cumulusTopFrom(towers, vary);
    if (h < 0.0 || h > 1.0)
    {
        return 0.0;
    }
    float dome = lerp(0.02 * h + 0.16 * h * h * h, 0.3 * h * h * h, towers) + 0.5 * (1.0 - smoothstep(0.0, 0.05, h));
    float cover = clamp(0.36 + (frame.agAirMix.y - 1.0) * 0.2 + 0.25 * frame.rainStrength + 0.15 * frame.thunderStrength
        + 0.12 * towers + 0.3 * field.y + 0.1 * building - 0.1 * mountain * mountainMorning(), 0.02, 0.95);
    float threshold = 1.0 - cover + dome;
    float body = cumulusBody();
    float grain = cumulusGrain();
    float3 p = worldPos + float3(cloudWind().x, 0.0, cloudWind().y);
    float2 warp = noise2d.SampleLevel(p.xz / 4096.0 + cumulusTime() * 0.0004, 0.0).rg - 0.5;
    p.xz += warp * 60.0;
    float puffFade = smoothstep(0.25, 0.5, stepSize / body);
    float towerFade = smoothstep(0.25, 0.5, stepSize / (4.0 * body));
    float2 region = cumulusRegion(field.z);
    float billows = lerp(cumulusBase(p / body, region), 0.5, puffFade);
    float base = billows;
    if (towers > 0.001)
    {
        float column = lerp(cumulusBase(p * float3(1.0, 2.0, 1.0) / (4.0 * body), region), 0.5, towerFade);
        base = lerp(billows, 0.6 * column + 0.4 * billows, towers);
    }
    float keep = 1.0 - lerp(puffFade, towerFade, towers);
    float spread = lerp(0.03, sqrt(0.0693 - 0.0597 * keep * keep), smoothstep(2.0, 16.0, stepSize));
    float4 n = float4(0.5);
    bool read = false;
    float3 q = (p + float3(0.0, 0.6, 0.0) * cumulusTime()) / grain;
    if (cumulusBillowOctaves() > 0 && detail > 0.0 && abs(base - threshold) < spread + 0.12)
    {
        n = cumulusNoise(q, region);
        read = true;
        float size = 0.5;
        float amount = 0.12;
        float bumps = 0.0;
        for (int k = 0; k < cumulusBillowOctaves(); k++)
        {
            float octave = k == 0 ? n.y : (k == 1 ? n.z : n.w);
            bumps += (octave - 0.5) * 2.0 * amount * (1.0 - smoothstep(0.25, 0.5, stepSize / (size * grain)));
            size *= 0.5;
            amount *= 0.5;
        }
        base += bumps * detail;
    }
    float fibreFade = 1.0 - smoothstep(0.25, 0.5, stepSize / grain);
    if (wisps * fibreFade > 0.0 && abs(base - threshold) < spread + 0.075 * wisps * fibreFade)
    {
        float upwind = lerp(cumulusBase((p + cumulusUpwind() * 0.5 * body) / body, region), 0.5, puffFade);
        float where = max(max((1.0 - smoothstep(0.0, 0.3, h)) * (1.0 + frame.rainStrength),
                              smoothstep(0.7, 0.95, h) * towers * frame.thunderStrength),
                          max(clamp((upwind - billows) * 8.0, 0.0, 1.0), 1.0 - smoothstep(-0.2, 0.1, field.y)));
        float fray = wisps * fibreFade * min(where, 1.0);
        base += (cumulusFibre(q, region) - 0.5) * 0.15 * fray;
    }
    float density = smoothstep(threshold - spread, threshold + spread, base);
    density *= 1.0 - smoothstep(0.8, 1.0, h);
    float lone = 0.0;
    if (wisps * fibreFade > 0.0 && density <= 0.0)
    {
        float hp = (worldPos.y - cloudAltitude()) / cumulusTopFrom(0.0, vary);
        if (hp < 0.6)
        {
            float mask = smoothstep(0.62, 0.78, noise2d.SampleLevel((worldPos.xz + cloudWind()) / (48.0 * body), 0.0).b);
            if (mask > 0.0)
            {
                float profile = sin(3.14159265 * clamp(hp * 1.6666666, 0.0, 1.0));
                lone = 0.05 * wisps * fibreFade * mask * profile * smoothstep(0.55, 0.75, cumulusFibre(q, region));
                density = max(density, lone);
            }
        }
    }
    if (density <= 0.0)
    {
        return 0.0;
    }
    density *= cloudWrap(worldPos, 16.0 * clamp(billows - 0.5, -0.25, 0.25));
    if (density <= 0.0 || detail <= 0.0 || lone > 0.0)
    {
        return density;
    }
    if (!read)
    {
        n = cumulusNoise(q, region);
    }
    float w = (1.0 - n.y) * 0.6 * (1.0 - smoothstep(0.25, 0.5, stepSize / grain))
            + (1.0 - n.z) * 0.4 * (1.0 - smoothstep(0.12, 0.25, stepSize / grain));
    float wear = w * 0.43 * detail * lerp(1.0, 0.3, h);
    return clamp((density - wear) / (1.0 - wear), 0.0, 1.0);
}

// cumulus.glsl cumulusDensity()
float cumulusDensity(float3 worldPos, float detail, float stepSize)
{
    return cumulusShape(worldPos, detail, stepSize, frame.agWisps.x * detail);
}

// cumulus.glsl cumulusLightDensity()
float cumulusLightDensity(float3 worldPos, float detail, float stepSize)
{
    return cumulusShape(worldPos, detail, stepSize, 0.0);
}
