#ifndef WATER_GLSL
#define WATER_GLSL
// Small moving waves as a normal, from four sines over the world position.
vec3 waterNormal(vec3 worldPos, vec3 flatNormal) {
#ifdef WAVING_WATER
    float t = frameTimeCounter;
    vec2 p = worldPos.xz;
    float dx = cos(p.x * 1.3 + t * 1.7) * 0.06 + cos((p.x + p.y) * 2.1 + t * 2.3) * 0.04;
    float dz = cos(p.y * 1.1 + t * 1.5) * 0.06 + cos((p.y - p.x) * 1.9 + t * 2.0) * 0.04;
    vec3 n = normalize(vec3(-dx, 1.0, -dz));
    // Only the top of the water waves; the sides keep their face normal.
    return abs(flatNormal.y) > 0.5 ? n * sign(flatNormal.y) : flatNormal;
#else
    return flatNormal;
#endif
}
#endif
