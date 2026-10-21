#ifndef FOG_GLSL
#define FOG_GLSL
#include "/lib/sky.glsl"

// The colour of the air seen in direction viewDir.
vec3 fogColorTo(vec3 viewDir) {
#if defined NETHER || defined END
    return skyColor(viewDir);
#else
    // Underground no sky can be seen: there the air fades to near black instead of to the daytime sky.
    float open = smoothstep(0.05, 0.6, float(eyeBrightnessSmooth.y) / 240.0);
    return mix(vec3(0.0006, 0.0007, 0.0009), skyColor(viewDir), open);
#endif
}

vec3 applyFog(vec3 color, vec3 viewPos) {
    float d = length(viewPos);
#if defined NETHER
    float density = agFogDensity * 0.008;
#elif defined END
    float density = agFogDensity * 0.004;
#else
    // Hot, dry places have a warm dusty haze; cold ones clear, crisp air.
    float density = agFogDensity * (0.0008 + 0.008 * rainStrength) * (1.0 + 0.4 * agHot - 0.3 * agCold);
#endif
    float amount = 1.0 - exp(-d * density);
#if !defined NETHER && !defined END
    // Aerial haze, growing with the square of the distance as Complementary Reimagined's does, and closer in at short
    // render distances: far hills soften into the air instead of showing every block side and plant on them.
    // In the golden hour it thins, so the low light can rake across far hillsides.
    float reach = d * 0.0055 * agFogDensity * max(1.0, 192.0 / max(far, 1.0)) * (1.0 + 0.4 * agHot - 0.3 * agCold)
        * (1.0 - 0.5 * goldenHour());
    amount = max(amount, 1.0 - exp(-reach * reach));
#endif
    amount = max(amount, smoothstep(far * 0.72, far, d));
    vec3 fog = fogColorTo(viewPos / d) * agFogTint;
#if !defined NETHER && !defined END
    fog *= mix(vec3(1.0), vec3(1.15, 1.0, 0.78), agHot) * mix(vec3(1.0), vec3(0.92, 0.98, 1.08), agCold);
    // The air between here and there is lit by the low sun too: in the golden hour the haze glows with its light,
    // all round and most toward the sun, rather than greying what it covers.
    float h = sunHeight();
    vec3 sunlitAir = sunTransmittance(h) * agSunTint * agSunStrength * smoothstep(0.0, 0.05, h) * (1.0 - rainStrength);
    fog += sunlitAir * (0.2 + 1.2 * scatterPhase(dot(viewPos / d, normalize(sunPosition)), 0.6)) * goldenHour();
#endif
    return mix(color, fog, clamp(amount, 0.0, 1.0));
}
#endif
