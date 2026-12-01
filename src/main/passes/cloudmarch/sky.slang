// The sky's colour and light, as the clouds use them: copied line for line from the built-in pack's lib/sky.glsl
// (each function names its original), which names this copy. CloudMarchDeviceTest runs the pack's GLSL against it.
import cloudmarch.frame;

// sky.glsl sunHeight()
float sunHeight()
{
    return dot(normalize(frame.sunPosition), normalize(frame.upPosition));
}

// sky.glsl dayAmount()
float dayAmount()
{
    return smoothstep(-0.14, 0.08, sunHeight());
}

// sky.glsl duskAmount()
float duskAmount()
{
    return clamp(1.0 - abs(sunHeight() - 0.05) * 5.0, 0.0, 1.0);
}

// sky.glsl goldenHour()
float goldenHour()
{
    float h = sunHeight();
    return min(smoothstep(-0.12, 0.0, h) * (1.0 - smoothstep(0.05, 0.55, h)) * frame.agTwilight.x, 1.0);
}

// sky.glsl twilightAmount()
float twilightAmount()
{
    float h = sunHeight();
    return smoothstep(-0.2, -0.1, h) * (1.0 - smoothstep(-0.01, 0.03, h));
}

// sky.glsl sunTransmittance()
float3 sunTransmittance(float h)
{
    float airMass = 1.0 / (max(h, 0.0) * 0.97 + 0.03);
    float3 through = exp(-float3(0.028, 0.1, 0.22) * frame.agTwilight2.w * (airMass - 1.0));
    float warmth = goldenHour() * smoothstep(0.03, 0.15, h) * 0.7;
    return through * lerp(float3(1.0), float3(1.05, 0.84, 0.6), warmth);
}

// sky.glsl scatterPhase()
float scatterPhase(float c, float g)
{
    return (1.0 - g * g) / (12.566 * pow(1.0 + g * g - 2.0 * g * c, 1.5));
}

// sky.glsl skyColor()
float3 skyColor(float3 viewDir)
{
    float up = clamp(dot(viewDir, normalize(frame.upPosition)), 0.0, 1.0);
    float day = dayAmount();
    float h = sunHeight();
    float3 zenith = lerp(float3(0.0015, 0.0025, 0.008), float3(0.05, 0.16, 0.55), day);
    float3 horizon = lerp(float3(0.005, 0.007, 0.016), float3(0.38, 0.54, 0.80), day);
    float gold = goldenHour();
    float3 sunDir = normalize(frame.sunPosition);
    float cosine = dot(viewDir, sunDir);
    float towardSun = max(cosine, 0.0);
    float3 goldHorizon = lerp(float3(0.30, 0.22, 0.25), float3(0.62, 0.38, 0.19), smoothstep(-0.4, 0.9, cosine));
    zenith = lerp(zenith, float3(0.07, 0.064, 0.098) * day, gold * 0.9);
    horizon = lerp(horizon, goldHorizon * day, gold);
    float3 sky = lerp(horizon, zenith, pow(up, 0.45)) * frame.agSkyTint.xyz;
    float bands = twilightAmount() * frame.agTwilight.y * smoothstep(0.0, 0.7, -cosine);
    float shadowTop = 0.02 + max(-h, 0.0) * 1.3;
    float earthShadow = 1.0 - smoothstep(shadowTop - 0.04, shadowTop + 0.01, up);
    float belt = smoothstep(shadowTop - 0.02, shadowTop + 0.02, up) * (1.0 - smoothstep(shadowTop + 0.05, shadowTop + 0.2, up));
    sky *= lerp(float3(1.0), float3(0.34, 0.43, 0.74), clamp(earthShadow * bands, 0.0, 1.0));
    sky *= lerp(float3(1.0), float3(1.7, 1.12, 1.3), clamp(belt * bands, 0.0, 1.5));
    float dusk = duskAmount();
    float low = 1.0 - up;
    float path = max(dusk, 0.5 * gold) * low * low * (0.6 + 0.9 * towardSun * towardSun);
    sky *= exp(-float3(0.0, 1.1, 3.0) * path);
    float3 trans = sunTransmittance(h);
    float3 sunLight = trans * frame.agSunTint.xyz * frame.agSunStrength.x * smoothstep(-0.1, 0.02, h) * (1.0 - frame.rainStrength);
    float glow = scatterPhase(cosine, 0.82) * 0.55 + scatterPhase(cosine, 0.5) * 0.5 * low * low;
    sky += sunLight * float3(1.0, 0.92, 0.88) * glow * (0.25 + 0.75 * gold) * (0.35 + 0.65 * low * low);
    float3 upNorm = normalize(frame.upPosition);
    float3 flatView = normalize(viewDir - upNorm * dot(viewDir, upNorm) + float3(0.0001, 0.0, 0.0));
    float3 flatSun = normalize(sunDir - upNorm * dot(sunDir, upNorm) + float3(0.0001, 0.0, 0.0));
    float below = max(-h, 0.0);
    float archTime = smoothstep(0.0, 0.03, below) * (1.0 - smoothstep(0.06, 0.21, below));
    float spread = pow(max(dot(flatView, flatSun), 0.0), lerp(2.0, 6.0, below / 0.2));
    float archHeight = 0.05 + 0.1 * (1.0 - below / 0.2);
    float3 archColor = lerp(float3(1.0, 0.36, 0.08), float3(1.0, 0.62, 0.32), clamp(up / archHeight, 0.0, 1.0));
    sky += archColor * 0.16 * archTime * spread * exp(-up / archHeight) * frame.agTwilight.y * (1.0 - frame.rainStrength);
    float t2 = towardSun * towardSun;
    float t4 = t2 * t2;
    float t8 = t4 * t4;
    float t16 = t8 * t8;
    float3 disc = float3(1.0, 0.88, 0.72) * frame.agSunTint.xyz * frame.agSunStrength.x * 60.0 * pow(trans, float3(0.6))
        * smoothstep(-0.06, 0.02, h) * (1.0 - frame.rainStrength);
    sky += disc * (pow(towardSun, 400.0) * 0.012 + t16 * 0.0015);
    float grey = dot(sky, float3(0.299, 0.587, 0.114));
    sky *= float3(1.0) - frame.agSkyWeather.y * float3(0.45, 0.25, 0.0);
    sky = lerp(sky, float3(grey * 0.85), frame.agSkyWeather.x);
    sky = lerp(sky, float3(grey) * float3(1.06, 1.03, 0.98), frame.agSkyWeather.z * (0.35 + 0.65 * low));
    return lerp(sky, float3(grey * 0.8), frame.rainStrength * 0.7);
}

// sky.glsl skyAmbient()
float3 skyAmbient()
{
    float3 upDir = normalize(frame.upPosition);
    float3 sunDir = normalize(frame.sunPosition);
    float3 side = normalize(sunDir - upDir * dot(sunDir, upDir) + float3(0.0001, 0.0, 0.0));
    float3 toward = normalize(side + upDir * 0.6);
    float3 away = normalize(-side + upDir * 0.6);
    float3 overhead = skyColor(upDir);
    return lerp(overhead, overhead * 0.5 + (skyColor(toward) + skyColor(away)) * 0.25, goldenHour());
}
