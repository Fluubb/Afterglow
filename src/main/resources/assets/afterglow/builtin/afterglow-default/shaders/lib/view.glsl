#ifndef VIEW_GLSL
#define VIEW_GLSL

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

float linearDepth(float depth) {
    float z = depth * 2.0 - 1.0;
    return -(gbufferProjectionInverse[2].z * z + gbufferProjectionInverse[3].z)
        / (gbufferProjectionInverse[2].w * z + gbufferProjectionInverse[3].w);
}
#endif
