#ifndef ENCODE_GLSL
#define ENCODE_GLSL
// Octahedral normal packing into two [0, 1] channels.
vec2 encodeNormal(vec3 n) {
    n /= abs(n.x) + abs(n.y) + abs(n.z);
    vec2 e = n.xy;
    if (n.z < 0.0) {
        e = (1.0 - abs(n.yx)) * vec2(n.x >= 0.0 ? 1.0 : -1.0, n.y >= 0.0 ? 1.0 : -1.0);
    }
    return e * 0.5 + 0.5;
}

vec3 decodeNormal(vec2 e) {
    e = e * 2.0 - 1.0;
    vec3 n = vec3(e, 1.0 - abs(e.x) - abs(e.y));
    float t = max(-n.z, 0.0);
    n.x += n.x >= 0.0 ? -t : t;
    n.y += n.y >= 0.0 ? -t : t;
    return normalize(n);
}

// Vanilla light coordinates to [0, 1] block and sky light.
vec2 lightLevels(vec2 lmcoord) {
    return clamp((lmcoord - 1.0 / 32.0) * 16.0 / 15.0, 0.0, 1.0);
}
#endif
