// The haze between the eye and the clouds: copied line for line from the built-in pack's lib/fog.glsl (each function
// names its original), which names this copy. CloudMarchDeviceTest runs the pack's GLSL against it.
import cloudmarch.frame;
import cloudmarch.sky;

// fog.glsl fogOpen()
float fogOpen(float skyLight)
{
    float eye = smoothstep(0.05, 0.6, float(frame.eyeBrightnessSmooth.y) / 240.0);
    return skyLight < 0.0 ? eye : max(eye, smoothstep(0.05, 0.6, skyLight));
}

// fog.glsl airSunlight()
float3 airSunlight()
{
    float h = sunHeight();
    return sunTransmittance(h) * frame.agSunTint.xyz * frame.agSunStrength.x * smoothstep(0.0, 0.05, h) * (1.0 - frame.rainStrength);
}

// fog.glsl hazeColorFromSky()
float3 hazeColorFromSky(float3 viewDir, float open, float3 rawSky)
{
    float3 fog = lerp(float3(0.0006, 0.0007, 0.0009), rawSky, open) * frame.agFogTint.xyz;
    fog *= lerp(float3(1.0), float3(1.15, 1.0, 0.78), frame.agHot.x) * lerp(float3(1.0), float3(0.92, 0.98, 1.08), frame.agCold.x)
        * frame.agFogMood.yzw;
    fog = lerp(fog, float3(dot(fog, float3(0.2126, 0.7152, 0.0722))) * 0.7, frame.rainStrength * 0.6);
    fog += airSunlight() * (0.3 + 2.0 * scatterPhase(dot(viewDir, normalize(frame.sunPosition)), 0.6)) * goldenHour() * open;
    return fog;
}

// fog.glsl hazeColorTo(viewDir, open)
float3 hazeColorTo(float3 viewDir, float open)
{
    return hazeColorFromSky(viewDir, open, skyColor(viewDir));
}

// fog.glsl hazeColorTo(viewDir)
float3 hazeColorTo(float3 viewDir)
{
    return hazeColorTo(viewDir, fogOpen(-1.0));
}

// fog.glsl HAZE_BASE, HAZE_HEIGHT, HAZE_FLOOR
static const float HAZE_BASE = 63.0;
static const float HAZE_HEIGHT = 56.0;
static const float HAZE_FLOOR = 0.3;

// fog.glsl hazeHeightShare()
float hazeHeightShare(float3 worldRay)
{
    float y0 = max(frame.cameraPosition.y, HAZE_BASE);
    float y1 = max(frame.cameraPosition.y + worldRay.y, HAZE_BASE);
    float e0 = exp(-(y0 - HAZE_BASE) / HAZE_HEIGHT);
    float e1 = exp(-(y1 - HAZE_BASE) / HAZE_HEIGHT);
    float rise = y1 - y0;
    float mean = abs(rise) < 0.01 ? e0 : HAZE_HEIGHT * (e0 - e1) / rise;
    return lerp(HAZE_FLOOR, 1.0, mean);
}

// fog.glsl hazeAmountWorld() (the overworld's)
float hazeAmountWorld(float3 viewPos, float3 worldRay, float d)
{
    float height = hazeHeightShare(worldRay);
    float density = frame.agFogDensity.x * (0.0008 + 0.008 * frame.rainStrength) * (1.0 + 0.4 * frame.agHot.x - 0.3 * frame.agCold.x) * height
        * frame.agFogMood.x;
    float amount = 1.0 - exp(-d * density);
    float awayFromSun = 1.0 - smoothstep(-0.2, 0.7, dot(viewPos / d, normalize(frame.sunPosition)));
    float reach = d * 0.0055 * frame.agFogDensity.x * max(1.0, 192.0 / max(frame.far, 1.0)) * (1.0 + 0.4 * frame.agHot.x - 0.3 * frame.agCold.x)
        * (1.0 - frame.agTwilight2.z * goldenHour() * awayFromSun) * sqrt(height * frame.agFogMood.x);
    amount = max(amount, 1.0 - exp(-reach * reach));
    return amount;
}

// fog.glsl worldEdgeFade()
float worldEdgeFade(float3 worldRay)
{
    return smoothstep(frame.far * 0.72, frame.far, length(worldRay.xz));
}

// fog.glsl CLOUD_BACKDROP_HAZE
static const float CLOUD_BACKDROP_HAZE = 1.0;

// fog.glsl backdropHazeLean()
float backdropHazeLean(float3 viewPos, float3 worldRay, float d, float edge)
{
    float haze = clamp(hazeAmountWorld(viewPos, worldRay, d), 0.0, 1.0);
    return (1.0 - edge) * haze * haze * CLOUD_BACKDROP_HAZE;
}

// fog.glsl fogAmountWorld()
float fogAmountWorld(float3 viewPos, float3 worldRay, float d)
{
    return max(hazeAmountWorld(viewPos, worldRay, d), worldEdgeFade(worldRay));
}
