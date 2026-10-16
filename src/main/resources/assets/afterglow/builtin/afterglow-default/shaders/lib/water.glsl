#ifndef WATER_GLSL
#define WATER_GLSL
// Moving waves as a normal: five sines running in different directions over the world position, the small ones faster.
// They calm with distance, where they would only shimmer, and grow in the rain.
vec3 waterNormal(vec3 worldPos, vec3 flatNormal, float distance) {
#ifdef WAVING_WATER
    float t = frameTimeCounter;
    vec2 p = worldPos.xz;
    vec2 slope = vec2(0.0);
    // Direction, then frequency, amplitude and speed.
    const vec2 D0 = vec2(1.0, 0.0);
    const vec2 D1 = vec2(0.7071, 0.7071);
    const vec2 D2 = vec2(-0.4061, 0.9138);
    const vec2 D3 = vec2(0.8944, -0.4472);
    const vec2 D4 = vec2(-0.8, -0.6);
    slope += D0 * cos(dot(D0, p) * 0.9 + t * 1.4) * 0.9 * 0.05;
    slope += D1 * cos(dot(D1, p) * 1.6 + t * 1.9) * 1.6 * 0.025;
    slope += D2 * cos(dot(D2, p) * 2.7 + t * 2.6) * 2.7 * 0.012;
    slope += D3 * cos(dot(D3, p) * 4.3 + t * 3.3) * 4.3 * 0.006;
    slope += D4 * cos(dot(D4, p) * 6.9 + t * 4.1) * 6.9 * 0.003;
    slope *= (1.0 + rainStrength) / (1.0 + distance * 0.02);
    vec3 n = normalize(vec3(-slope.x, 1.0, -slope.y));
    // Only the top of the water waves; the sides keep their face normal.
    return abs(flatNormal.y) > 0.5 ? n * sign(flatNormal.y) : flatNormal;
#else
    return flatNormal;
#endif
}
#endif
