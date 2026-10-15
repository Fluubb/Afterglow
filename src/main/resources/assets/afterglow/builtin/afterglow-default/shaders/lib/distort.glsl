#ifndef DISTORT_GLSL
#define DISTORT_GLSL
// More shadow-map texels near the player. The z scale keeps far casters inside the depth range.
vec2 distortShadow(vec2 p) {
    float factor = length(p) * 0.85 + 0.15;
    return p / factor;
}
const float SHADOW_Z_SCALE = 0.2;
#endif
