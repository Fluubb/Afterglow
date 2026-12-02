// What every cloud style shares, as the Cumulus march uses it: where the layer is, the wind, the curved sky, the
// light and the haze. Copied line for line from the built-in pack's lib/clouds/common.glsl (each function names its
// original), which names this copy. CloudMarchDeviceTest runs the pack's GLSL against it.
import cloudmarch.frame;
import cloudmarch.sky;
import cloudmarch.fog;
import cloudmarch.horizon;

// common.glsl CLOUD_EARTH_RADIUS
static const float CLOUD_EARTH_RADIUS = 60000.0;

// common.glsl cloudAltitude(), Cumulus only (CLOUDS == 4): the day's base (agCloudBase) is added, as a cumulus
// base is where rising air cools to its dew point, so it climbs as the day warms the ground and the spread between
// temperature and dew point grows.
float cloudAltitude()
{
    float game = isnan(frame.cloudHeight) ? 192.0 : frame.cloudHeight;
    return game + frame.agClouds.x + frame.agCloudBase.x;
}

// common.glsl cloudTime()
float cloudTime()
{
    return frame.afterglowWorldSeconds;
}

// common.glsl cloudWind(): worked out once per invocation (cloudFrameStart), since it depends on the frame alone;
// windNow() is the original's body.
float2 windNow()
{
    float a = radians(frame.agClouds.z);
    return -float2(cos(a), sin(a)) * 2.1 * frame.agClouds.y * cloudTime();
}

static float2 frameWind = float2(0.0);
static float3 frameSkyLight = float3(0.0);

// The values the march reads at every step that depend on the frame alone, worked out once before it: the same
// computation, so the same bits, done once instead of at every step (the -O0 build hoists nothing).
void cloudFrameStart()
{
    frameWind = windNow();
    frameSkyLight = cloudSkyLightWith(skyAmbient());
}

float2 cloudWind()
{
    return frameWind;
}

// common.glsl shellHits()
float2 shellHits(float eyeY, float dirY, float altitude)
{
    float R = CLOUD_EARTH_RADIUS;
    float b = (R + eyeY) * dirY;
    float c = (eyeY - altitude) * (eyeY + altitude + 2.0 * R);
    float disc = b * b - c;
    if (disc < 0.0)
    {
        return float2(-1.0);
    }
    float q = -b - (b < 0.0 ? -1.0 : 1.0) * sqrt(disc);
    if (q == 0.0)
    {
        return float2(-1.0);
    }
    float t0 = q;
    float t1 = c / q;
    float2 t = float2(min(t0, t1), max(t0, t1));
    if (t.x < 0.0)
    {
        t = float2(t.y, -1.0);
    }
    return t.x < 0.0 ? float2(-1.0) : t;
}

// common.glsl onCurvedSky()
float3 onCurvedSky(float3 worldPos)
{
    float across = length(worldPos.xz - frame.cameraPosition.xz);
    float height = length(float2(across, worldPos.y + CLOUD_EARTH_RADIUS)) - CLOUD_EARTH_RADIUS;
    return float3(worldPos.x, height, worldPos.z);
}

// common.glsl layerSpan()
float2 layerSpan(float eyeY, float dirY, float bottom, float top)
{
    float2 b = shellHits(eyeY, dirY, bottom);
    float2 t = shellHits(eyeY, dirY, top);
    float2 span;
    if (eyeY < bottom)
    {
        if (HORIZON)
        {
            if (b.x < 0.0 || (dirY <= 0.0 && horizonHit(eyeY, dirY, min(HORIZON_SEA, eyeY - 4.0)) >= 0.0))
            {
                return float2(-1.0);
            }
        }
        else if (dirY <= 0.0 || b.x < 0.0)
        {
            return float2(-1.0);
        }
        span = float2(b.x, t.x);
    }
    else if (eyeY > top)
    {
        if (t.x < 0.0)
        {
            return float2(-1.0);
        }
        span = float2(t.x, b.x >= 0.0 ? b.x : t.y);
    }
    else
    {
        span = float2(0.0, dirY > 0.0 ? t.x : (b.x >= 0.0 ? b.x : t.x));
    }
    if (span.y < 0.0 || span.x > 16000.0)
    {
        return float2(-1.0);
    }
    return float2(span.x, min(span.y, 16000.0));
}

// common.glsl cloudSunLightAt()
float3 cloudSunLightAt(float above)
{
    float h = sunHeight() + min(above, 600.0) * 0.00025;
    float3 sunLight = float3(1.0, 0.88, 0.72) * frame.agSunTint.xyz * frame.agSunStrength.x * 2.6 * pow(sunTransmittance(h + 0.04), float3(0.8));
    sunLight *= lerp(float3(1.0), float3(1.12, 0.9, 0.95), goldenHour());
    return sunLight * smoothstep(-0.05, 0.02, h) + float3(0.05, 0.06, 0.09) * frame.agMoonStrength.x * smoothstep(0.04, 0.16, -sunHeight());
}

// common.glsl cloudSkyLightWith()
float3 cloudSkyLightWith(float3 amb)
{
    float3 skyLight = amb * frame.agSkyStrength.x;
    return lerp(skyLight, float3(dot(skyLight, float3(0.2126, 0.7152, 0.0722))), 0.25 + 0.6 * goldenHour());
}

// common.glsl cloudSkyLight(): cloudSkyLightWith(skyAmbient()), worked out once per invocation (cloudFrameStart).
float3 cloudSkyLight()
{
    return frameSkyLight;
}

// common.glsl cloudAfterglow()
float3 cloudAfterglow(float3 viewDir)
{
    float h = sunHeight();
    float sunSide = max(dot(viewDir, normalize(frame.sunPosition)), 0.0);
    float depth = clamp(-h / 0.12, 0.0, 1.0);
    float3 afterglow = lerp(float3(1.0, 0.5, 0.36), float3(0.8, 0.24, 0.26), depth) * frame.agSunTint.xyz * frame.agSunStrength.x;
    float afterglowTime = smoothstep(-0.12, -0.04, h) * (1.0 - smoothstep(-0.01, 0.03, h));
    return afterglow * afterglowTime * frame.agTwilight.z * (0.3 + 0.7 * sunSide * sunSide) * 0.3 * (1.0 - frame.rainStrength);
}

// common.glsl cloudHazeFromSky()
float3 cloudHazeFromSky(float3 premultiplied, float alpha, float3 viewDir, float d, float3 rawSky)
{
    float amount = 1.0 - exp(-d * 0.00045 * frame.agFogDensity.x * (1.0 + 6.0 * frame.rainStrength));
    return premultiplied * (1.0 - amount) + hazeColorFromSky(viewDir, fogOpen(-1.0), rawSky) * alpha * amount;
}

// common.glsl cloudHaze()
float3 cloudHaze(float3 premultiplied, float alpha, float3 viewDir, float d)
{
    return cloudHazeFromSky(premultiplied, alpha, viewDir, d, skyColor(viewDir));
}
