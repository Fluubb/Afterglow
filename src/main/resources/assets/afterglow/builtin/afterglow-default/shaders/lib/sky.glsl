#ifndef SKY_GLSL
#define SKY_GLSL
// 1 by day, 0 by night, smooth through dawn and dusk.
float dayAmount() {
    return smoothstep(-0.12, 0.2, dot(normalize(sunPosition), normalize(upPosition)));
}

// Orange near the horizon around sunrise and sunset.
float duskAmount() {
    float h = dot(normalize(sunPosition), normalize(upPosition));
    return clamp(1.0 - abs(h - 0.05) * 5.0, 0.0, 1.0);
}

vec3 skyColor(vec3 viewDir) {
    float up = clamp(dot(viewDir, normalize(upPosition)), 0.0, 1.0);
    float day = dayAmount();
    // Linear light: final turns these into the colours shown.
    vec3 zenith = mix(vec3(0.0015, 0.0025, 0.008), vec3(0.05, 0.16, 0.55), day) * agSkyTint;
    vec3 horizon = mix(vec3(0.005, 0.007, 0.016), vec3(0.38, 0.54, 0.80), day);
    float towardSun = pow(max(dot(viewDir, normalize(sunPosition)), 0.0), 3.0);
    horizon = mix(horizon, vec3(1.0, 0.32, 0.08), duskAmount() * (0.35 + 0.65 * towardSun));
    vec3 sky = mix(horizon, zenith, pow(up, 0.55));
    float grey = dot(sky, vec3(0.299, 0.587, 0.114));
    return mix(sky, vec3(grey * 0.8), rainStrength * 0.7);
}
#endif
