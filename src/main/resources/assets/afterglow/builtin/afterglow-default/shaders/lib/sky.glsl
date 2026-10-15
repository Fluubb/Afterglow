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
    vec3 zenith = mix(vec3(0.010, 0.014, 0.032), vec3(0.22, 0.42, 0.85), day) * agSkyTint;
    vec3 horizon = mix(vec3(0.030, 0.038, 0.065), vec3(0.68, 0.80, 0.95), day);
    float towardSun = pow(max(dot(viewDir, normalize(sunPosition)), 0.0), 3.0);
    horizon = mix(horizon, vec3(1.05, 0.48, 0.22), duskAmount() * (0.35 + 0.65 * towardSun));
    vec3 sky = mix(horizon, zenith, pow(up, 0.55));
    float grey = dot(sky, vec3(0.299, 0.587, 0.114));
    return mix(sky, vec3(grey * 0.8), rainStrength * 0.7);
}
#endif
