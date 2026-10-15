#ifndef FOG_GLSL
#define FOG_GLSL
#include "/lib/sky.glsl"

vec3 applyFog(vec3 color, vec3 viewPos) {
    float d = length(viewPos);
    float density = agFogDensity * (0.0012 + 0.008 * rainStrength);
    float amount = 1.0 - exp(-d * density);
    amount = max(amount, smoothstep(far * 0.72, far, d));
    vec3 fog = skyColor(viewPos / d) * agFogTint;
    return mix(color, fog, clamp(amount, 0.0, 1.0));
}
#endif
