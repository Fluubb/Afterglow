// The march through the Cumulus layer: copied line for line from the built-in pack's lib/clouds/march.glsl, with the
// defines lib/clouds.glsl gives it for Cumulus (CLOUD_DENSITY cumulusDensity, CLOUD_LIGHT_DENSITY cumulusLightDensity,
// CLOUD_HEIGHT_IN cumulusHeightIn, sigma 0.3, light reach 2.2, near clear, far fade at CUMULUS_FAR, lightning,
// afterglow shading, sun by height, two detailed light reads from High up), and cloudsTo from lib/clouds.glsl. Each
// function names its original, and those files name this copy. CloudMarchDeviceTest runs the pack's GLSL against it.
import cloudmarch.frame;
import cloudmarch.inputs;
import cloudmarch.sky;
import cloudmarch.clouds;
import cloudmarch.cumulus;

// march.glsl CLOUD_STEPS: steps through the layer, by Cloud Quality.
int cloudSteps()
{
    return QUALITY == 1 ? 8 : (QUALITY == 3 ? 24 : (QUALITY == 4 ? 40 : 16));
}

// march.glsl CLOUD_LIGHT_READS: reads toward the sun for the light, by Cloud Quality.
int cloudLightReads()
{
    return QUALITY == 1 ? 2 : (QUALITY == 3 ? 4 : (QUALITY == 4 ? 6 : 3));
}

// march.glsl CLOUD_DETAIL: 0 at Low, else 1.
float cloudDetail()
{
    return QUALITY == 1 ? 0.0 : 1.0;
}

// The pixel the march is for (CLOUD_PIXEL: deferred1_a's cloudPixel), set by the entry point.
static int2 cloudPixel = int2(0);

// march.glsl cloudMarchDistance: how far off the clouds the last march found lie.
static float cloudMarchDistance = 1e6;

// GLSL's mod (OpFMod), which Slang's fmod is not.
float glslMod(float x, float y)
{
    return spirv_asm { result:$$float = OpFMod $x $y };
}

// march.glsl cloudDither(ivec2)
float cloudDither(int2 pixel)
{
    float n = noise2d.Load(int3(pixel & 63, 0)).a;
    return frac(n + glslMod(float(frame.frameCounter), 1024.0) * 0.618034);
}

// march.glsl cloudDither()
float cloudDither()
{
    return cloudDither(cloudPixel);
}

// march.glsl cloudDepthToSun()
float cloudDepthToSun(float3 worldPos, float3 toSun)
{
    const float AT[6] = { 1.5, 4.0, 9.0, 18.0, 30.0, 45.0 };
    float tau = 0.0;
    float last = 0.0;
    for (int i = 0; i < cloudLightReads(); i++)
    {
        float at = AT[i] * 2.2;
        float detail = QUALITY >= 3 ? (i < 2 ? cloudDetail() : 0.0) : 0.0;
        tau += cumulusLightDensity(worldPos + toSun * at, detail, at - last) * (at - last);
        last = at;
    }
    return tau * 0.3 * (1.0 + 0.5 * frame.rainStrength);
}

// march.glsl cloudLightThrough()
float3 cloudLightThrough(float3 viewDir, float3 worldPos, float density, float tau)
{
    float v = cumulusHeightIn(worldPos);
    float c = dot(viewDir, normalize(frame.shadowLightPosition));
    float energy = 0.0;
    for (int o = 0; o < 3; o++)
    {
        float k = pow(0.38, float(o));
        float phase = lerp(scatterPhase(c, 0.6 * k), scatterPhase(c, -0.3 * k), 0.3) * 12.566;
        energy += k * exp(-tau * pow(0.6, float(o))) * phase;
    }
    float powder = 1.0 - exp(-2.0 * density * 6.0);
    float3 sun = cloudSunLightAt(max(worldPos.y - cloudAltitude(), 0.0)) * (1.0 - 0.7 * frame.rainStrength);
    return sun * energy * lerp(1.0, powder, 0.6 * smoothstep(0.0, 0.6, tau)) * 0.9
        + cloudSkyLight() * lerp(0.35, 1.0, v) * (1.0 - 0.25 * frame.rainStrength)
        + sun * 0.015 * (1.0 - v)
        + cloudAfterglow(viewDir) * (1.0 - v) * (1.0 - v) * 1.2 * (exp(-tau * 0.6) + 0.12)
        + cloudLightning(worldPos)
        ;
}

// march.glsl cloudLightAt()
float3 cloudLightAt(float3 viewDir, float3 worldPos, float3 toSun, float density)
{
    return cloudLightThrough(viewDir, worldPos, density, cloudDepthToSun(worldPos, toSun));
}

// march.glsl marchDistance()
float marchDistance(float start, float len, float u)
{
    float curve = len / max(start + len, 1.0);
    return start + len * lerp(u, u * u, curve);
}

// march.glsl marchClouds()
float4 marchClouds(float3 viewDir, float3 dir, float2 span, float sceneDistance)
{
    float end = min(span.y, sceneDistance);
    if (end <= span.x)
    {
        return float4(0.0);
    }
    int n = int(min(2.0 * float(cloudSteps()), max(float(cloudSteps()), (end - span.x) / 24.0)));
    float len = end - span.x;
    float curve = len / max(span.x + len, 1.0);
    float jitter = cloudDither();
    float3 toSun = mul((float3x3)frame.gbufferModelViewInverse, normalize(frame.shadowLightPosition));
    float T = 1.0;
    float3 color = float3(0.0);
    float distSum = 0.0;
    for (int i = 0; i < n; i++)
    {
        float u = (float(i) + jitter) / float(n);
        float t = marchDistance(span.x, len, u);
        float ds = len * lerp(1.0, 2.0 * max(u, 0.5 / float(n)), curve) / float(n);
        float3 p = onCurvedSky(frame.cameraPosition + dir * t);
        float density = cumulusDensity(p, cloudDetail(), ds);
        if (density > 0.0)
        {
            float stepT = exp(-0.3 * (1.0 + 0.5 * frame.rainStrength) * density * ds);
            float3 S = cloudLightAt(viewDir, p, toSun, density);
            color += T * S * (1.0 - stepT);
            distSum += t * T * (1.0 - stepT);
            T *= stepT;
            if (T < 0.02)
            {
                break;
            }
        }
    }
    float alpha = 1.0 - T;
    if (alpha <= 0.0)
    {
        return float4(0.0);
    }
    float d = distSum / max(alpha, 1e-4);
    cloudMarchDistance = d;
    float keep = 1.0 - smoothstep(0.85 * cumulusFar(), cumulusFar(), d);
    color *= keep;
    alpha *= keep;
    if (alpha <= 0.0)
    {
        return float4(0.0);
    }
    float3 seen = cloudHaze(color * frame.agCloudTint.xyz, alpha, viewDir, d);
    seen = lerp(color * frame.agCloudTint.xyz, seen, smoothstep(150.0, 600.0, d));
    seen = lerp(seen, skyColor(viewDir) * frame.agSkyStrength.x * alpha, 0.7 * smoothstep(0.35 * cumulusFar(), cumulusFar(), d));
    return float4(seen, alpha);
}

// clouds.glsl cloudsTo(): the clouds seen in a direction (view space) nearer than sceneDistance.
float4 cloudsTo(float3 viewDir, float sceneDistance)
{
    float3 dir = mul((float3x3)frame.gbufferModelViewInverse, viewDir);
    float2 span = layerSpan(frame.cameraPosition.y, dir.y, cloudAltitude(), cumulusLayerTop());
    if (span.x < 0.0 || span.x > min(sceneDistance, cumulusFar()))
    {
        return float4(0.0);
    }
    return marchClouds(viewDir, dir, float2(span.x, min(span.y, cumulusFar())), sceneDistance);
}
