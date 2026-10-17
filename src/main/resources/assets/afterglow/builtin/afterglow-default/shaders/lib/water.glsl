#ifndef WATER_GLSL
#define WATER_GLSL
// Moving waves: three layers of smooth noise drifting in different directions at different scales, so no pattern
// repeats. waterSlope gives the surface's world-space slope (dh/dx, dh/dz). The waves calm with distance, where they
// would only shimmer, and grow in the rain.

float waveHash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// Value noise and its two derivatives.
vec3 waveNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    vec2 du = 6.0 * f * (1.0 - f);
    float a = waveHash(i);
    float b = waveHash(i + vec2(1.0, 0.0));
    float c = waveHash(i + vec2(0.0, 1.0));
    float d = waveHash(i + vec2(1.0, 1.0));
    float k = a - b - c + d;
    return vec3(a + (b - a) * u.x + (c - a) * u.y + k * u.x * u.y,
        du * vec2(b - a + k * u.y, c - a + k * u.x));
}

// One layer: noise at a frequency, turned by a rotation so the grids of the layers do not line up, drifting.
vec2 waveLayer(vec2 p, mat2 turn, float frequency, float amplitude, vec2 drift) {
    vec3 n = waveNoise(turn * p * frequency + drift);
    // The chain rule back through the turn and the frequency.
    return (n.yz * turn) * frequency * amplitude;
}

vec2 waterSlope(vec3 worldPos, float distance) {
#ifdef WAVING_WATER
    float t = frameTimeCounter;
    vec2 p = worldPos.xz;
    vec2 slope = waveLayer(p, mat2(0.8, 0.6, -0.6, 0.8), 0.32, 0.20, vec2(0.21, 0.13) * t);
    slope += waveLayer(p, mat2(0.28, -0.96, 0.96, 0.28), 0.85, 0.065, vec2(-0.37, 0.29) * t);
    slope += waveLayer(p, mat2(-0.5, 0.866, -0.866, -0.5), 2.1, 0.02, vec2(0.55, -0.62) * t);
    return slope * (1.0 + rainStrength) / (1.0 + distance * 0.025);
#else
    return vec2(0.0);
#endif
}

// The world-space normal of the water's top from its slope.
vec3 waterNormal(vec2 slope) {
    return normalize(vec3(-slope.x, 1.0, -slope.y));
}
#endif
