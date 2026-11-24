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
