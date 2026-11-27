// The march through the Cumulus layer: copied line for line from the built-in pack's lib/clouds/march.glsl, with the
// defines lib/clouds.glsl gives it for Cumulus (CLOUD_DENSITY cumulusDensity, CLOUD_LIGHT_DENSITY cumulusLightDensity,
// CLOUD_HEIGHT_IN cumulusHeightIn, sigma 0.3, light reach 2.2, near clear, the air (CLOUD_AIR), far fade at
// CUMULUS_FAR, lightning, afterglow shading, sun by height; from High up two detailed light reads, the adaptive march
// with cumulusEmpty, and for the giants three far light reads of weight 0.12), and cloudsTo from lib/clouds.glsl.
// Each function names its original, and those files name this copy. CloudMarchDeviceTest runs the pack's GLSL
// against it.
import cloudmarch.frame;
import cloudmarch.inputs;
import cloudmarch.sky;
import cloudmarch.fog;
import cloudmarch.horizon;
import cloudmarch.clouds;
import cloudmarch.clusters;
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
    // CLOUD_LIGHT_FAR_READS 3, CLOUD_LIGHT_FAR_WEIGHT 0.12 (CUMULUS_GIANTS), and CUMULUS_DEEP_SHADE.
    if (cumulusGiants())
    {
        float mass = 0.0;
        for (int i = 0; i < 3; i++)
        {
            float at = last * 2.2;
            mass += cumulusLightDensity(worldPos + toSun * at, 0.0, at - last) * (at - last);
            last = at;
        }
        tau += mass * 0.12;
        tau += cumulusMassToSun(worldPos, toSun, last) * 0.12 * 0.5;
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
    // CUMULUS_DEEP_SHADE: the underside of a giant sees least of the sky.
    float skyBelow = cumulusGiants() ? lerp(0.35, 0.18, cumulusGiantHere) : 0.35;
    return sun * energy * lerp(1.0, powder, 0.6 * smoothstep(0.0, 0.6, tau)) * 0.9
        + cloudSkyLight() * lerp(skyBelow, 1.0, v) * (1.0 - 0.25 * frame.rainStrength)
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

// march.glsl cloudAir() (CLOUD_AIR)
float3 cloudAir(float3 premultiplied, float alpha, float3 viewDir, float3 dir, float d)
{
    float low;
    if (HORIZON)
    {
        low = 1.0 + 5.0 * exp(-abs(dir.y) * 20.0) * exp(-max(frame.cameraPosition.y - cloudAltitude(), 0.0) / 600.0);
    }
    else
    {
        low = 1.0 + 2.0 * exp(-abs(dir.y) * 20.0) * exp(-max(frame.cameraPosition.y - cloudAltitude(), 0.0) / 600.0);
    }
    float3 taken = 1.0 - exp(-d * 0.0003 * frame.agFogDensity.x * (1.0 + 6.0 * frame.rainStrength) * low * float3(0.7, 0.9, 1.25));
    float3 air = lerp(skyColor(viewDir) * frame.agSkyStrength.x, hazeColorTo(viewDir), frame.rainStrength);
    if (HORIZON)
    {
        if (dir.y < 0.0)
        {
            air = horizonColor(viewDir, dir, air);
        }
    }
    return premultiplied * (1.0 - taken) + air * alpha * taken;
}

// march.glsl marchSpan() with CLOUD_ADAPTIVE and CLOUD_EMPTY cumulusEmpty (High and up)
void marchSpanAdaptive(float3 viewDir, float3 dir, float3 toSun, float2 span, float end, float jitter, inout float T,
                       inout float3 color, inout float distSum)
{
    end = min(span.y, end);
    if (span.x < 0.0 || end <= span.x || T < 0.02)
    {
        return;
    }
    float pixel = 3.0 / (frame.gbufferProjection[1][1] * frame.viewHeight);
    int budget = 5 * cloudSteps();
    float t = span.x;
    float guard = -1.0;
    float stride = max(6.0, t * pixel);
    t += stride * jitter;
    for (int i = 0; i < budget && t < end; i++)
    {
        float fine = max(6.0, t * pixel) * (1.0 + 5.0 * smoothstep(0.5, 1.0, float(i) / float(budget)));
        float3 p = onCurvedSky(frame.cameraPosition + dir * t);
        if (cumulusEmpty(p))
        {
            stride = t < guard ? min(max(stride, fine) * 1.4, 4.0 * fine) : min(max(stride, fine) * 2.0, 600.0);
            t += stride;
            continue;
        }
        if (stride > 4.5 * fine)
        {
            guard = t;
            t -= stride;
            stride = 4.0 * fine;
            t += stride;
            continue;
        }
        float density = cumulusDensity(p, cloudDetail(), fine);
        if (density <= 0.0)
        {
            stride = min(max(stride, fine) * 1.4, 4.0 * fine);
            t += stride;
            continue;
        }
        if (stride > 1.5 * fine)
        {
            t -= stride;
            stride = fine;
            t += stride * (0.5 + 0.5 * jitter);
            continue;
        }
        float stepT = exp(-0.3 * (1.0 + 0.5 * frame.rainStrength) * density * stride);
        float3 S = cloudLightAt(viewDir, p, toSun, density);
        color += T * S * (1.0 - stepT);
        distSum += t * T * (1.0 - stepT);
        T *= stepT;
        if (T < 0.02)
        {
            break;
        }
        stride = fine;
        t += stride;
    }
}

// march.glsl marchSpan() without CLOUD_ADAPTIVE (Low and Medium)
void marchSpanEven(float3 viewDir, float3 dir, float3 toSun, float2 span, float end, float jitter, inout float T,
                   inout float3 color, inout float distSum)
{
    end = min(span.y, end);
    if (span.x < 0.0 || end <= span.x || T < 0.02)
    {
        return;
    }
    int n = int(min(2.0 * float(cloudSteps()), max(float(cloudSteps()), (end - span.x) / 24.0)));
    float len = end - span.x;
    float curve = len / max(span.x + len, 1.0);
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
}

// march.glsl marchSpan(): CLOUD_ADAPTIVE from Cloud Quality 3 up.
void marchSpan(float3 viewDir, float3 dir, float3 toSun, float2 span, float end, float jitter, inout float T,
               inout float3 color, inout float distSum)
{
    if (QUALITY >= 3)
    {
        marchSpanAdaptive(viewDir, dir, toSun, span, end, jitter, T, color, distSum);
    }
    else
    {
        marchSpanEven(viewDir, dir, toSun, span, end, jitter, T, color, distSum);
    }
}

// march.glsl marchClouds(viewDir, dir, span, after, sceneDistance)
float4 marchClouds(float3 viewDir, float3 dir, float2 span, float2 after, float sceneDistance)
{
    float jitter = cloudDither();
    float3 toSun = mul((float3x3)frame.gbufferModelViewInverse, normalize(frame.shadowLightPosition));
    float T = 1.0;
    float3 color = float3(0.0);
    float distSum = 0.0;
    marchSpan(viewDir, dir, toSun, span, sceneDistance, jitter, T, color, distSum);
    marchSpan(viewDir, dir, toSun, after, sceneDistance, jitter, T, color, distSum);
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
    float3 seen = cloudAir(color * frame.agCloudTint.xyz, alpha, viewDir, dir, d);
    seen = lerp(color * frame.agCloudTint.xyz, seen, smoothstep(150.0, 600.0, d));
    return float4(seen, alpha);
}

// clouds.glsl cloudsTo(): the clouds seen in a direction (view space) nearer than sceneDistance.
float4 cloudsTo(float3 viewDir, float sceneDistance)
{
    float3 dir = mul((float3x3)frame.gbufferModelViewInverse, viewDir);
    float reach = min(sceneDistance, cumulusFar());
    float2 span;
    if (QUALITY >= 3)
    {
        span = layerSpan(frame.cameraPosition.y, dir.y, cloudAltitude(), cumulusLayerTop());
    }
    else
    {
        span = layerSpan(frame.cameraPosition.y, dir.y, cloudAltitude(), cumulusLowTop());
    }
    if (span.x < 0.0 || span.x > reach)
    {
        return float4(0.0);
    }
    span.y = min(span.y, cumulusFar());
    return marchClouds(viewDir, dir, span, float2(-1.0), sceneDistance);
}
