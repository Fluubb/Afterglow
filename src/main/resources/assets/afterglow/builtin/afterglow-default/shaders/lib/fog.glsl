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
    float density = agFogDensity * (0.0012 + 0.008 * rainStrength) * (1.0 + 0.8 * agHot - 0.3 * agCold);
#endif
    float amount = 1.0 - exp(-d * density);
    amount = max(amount, smoothstep(far * 0.72, far, d));
    vec3 fog = fogColorTo(viewPos / d) * agFogTint;
#if !defined NETHER && !defined END
    fog *= mix(vec3(1.0), vec3(1.15, 1.0, 0.78), agHot) * mix(vec3(1.0), vec3(0.92, 0.98, 1.08), agCold);
#endif
    return mix(color, fog, clamp(amount, 0.0, 1.0));
}
#endif
