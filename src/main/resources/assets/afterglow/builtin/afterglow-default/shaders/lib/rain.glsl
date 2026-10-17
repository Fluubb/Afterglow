#ifndef RAIN_GLSL
#define RAIN_GLSL
// Wet ground after rain. Both deferred (darker, glossier ground) and composite (reflections in puddles) work out
// where it is wet from the same values, so nothing has to be stored between them.

float rainHash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float rainNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(rainHash(i), rainHash(i + vec2(1.0, 0.0)), f.x),
        mix(rainHash(i + vec2(0.0, 1.0)), rainHash(i + vec2(1.0, 1.0)), f.x), f.y);
}

// How wet a surface under open sky is: 0 when dry or sheltered.
float wetAmount(float skyLight) {
#if defined NETHER || defined END
    return 0.0;
#else
    return wetness * smoothstep(0.87, 0.97, skyLight) * agAirMix.z;
#endif
}

// Puddles: patches on flat tops, which grow as the ground gets wetter.
float puddleAmount(vec3 worldPos, vec3 worldNormal, float skyLight) {
    float wet = wetAmount(skyLight);
    if (wet <= 0.0 || worldNormal.y < 0.9) {
        return 0.0;
    }
    float n = rainNoise(worldPos.xz * 0.3) * 0.7 + rainNoise(worldPos.xz * 1.1) * 0.3;
    return smoothstep(0.6 - 0.15 * wet, 0.66 - 0.15 * wet, n) * wet;
}
#endif
