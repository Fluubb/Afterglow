#version 430 compatibility
// Bakes the noise Cumulus clouds are shaped from (lib/clouds/cumulus.glsl) into a 3D pack image, once: while the flag
// image still holds 0, which a new image does (the pack loaded, or the screen resized). shadowcomp2 sets the flag
// after this has run, so no part of the volume sees it early and skips its share.
//   r     the billows: value noise, 8 cells to a tile and two finer octaves, made a little lumpier by cellular noise;
//   g b a the wear: inverted cellular noise (1 at a cell's centre) at 16, 32 and 64 cells to a tile, each with two
//         finer octaves.
// The tile is 128 texels each way. The image is 129: texel 128 holds texel 0 again, since pack images are read clamped
// to their edge, so a read between texel 127 and 128 blends across the seam as a repeating tile should.
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"

layout (local_size_x = 4, local_size_y = 4, local_size_z = 4) in;
// Each invocation bakes a block of 4 texels each way, so after the bake the frames that only find the flag set start
// few groups: 129 / 16 each way, rounded up.
const ivec3 workGroups = ivec3(9, 9, 9);

#ifdef CUMULUS_NOISE_3D
uniform image3D cloud_noise_img;
uniform uimage2D cloud_flags_img;

// A lattice point taken round its period, so the noise repeats every tile.
ivec3 wrapCell(ivec3 c, int period) {
    return ((c % period) + period) % period;
}

// 0..1 from a lattice point.
vec3 cellHash(ivec3 c) {
    uvec3 q = uvec3(c) * uvec3(1597334673u, 3812015801u, 2798796415u);
    uvec3 n = (q.xxx ^ q.yyy ^ q.zzz) * uvec3(1597334673u, 3812015801u, 2798796415u);
    n ^= n >> 16u;
    return vec3(n) / 4294967295.0;
}

// Smooth value noise at x (in cells) repeating every period cells.
float valueNoise(vec3 x, int period) {
    ivec3 i = ivec3(floor(x));
    vec3 f = fract(x);
    vec3 u = f * f * (3.0 - 2.0 * f);
    float v[8];
    for (int k = 0; k < 8; k++) {
        ivec3 o = ivec3(k & 1, (k >> 1) & 1, (k >> 2) & 1);
        v[k] = cellHash(wrapCell(i + o, period)).x;
    }
    return mix(mix(mix(v[0], v[1], u.x), mix(v[2], v[3], u.x), u.y),
               mix(mix(v[4], v[5], u.x), mix(v[6], v[7], u.x), u.y), u.z);
}

// Inverted cellular noise at x (in cells) repeating every period cells: 1 at a cell's point, falling toward 0
// between them.
float cellular(vec3 x, int period) {
    ivec3 i = ivec3(floor(x));
    vec3 f = fract(x);
    float d = 1e9;
    for (int k = 0; k < 27; k++) {
        ivec3 o = ivec3(k % 3, (k / 3) % 3, k / 9) - 1;
        vec3 point = vec3(o) + cellHash(wrapCell(i + o, period));
        vec3 r = point - f;
        d = min(d, dot(r, r));
    }
    return 1.0 - clamp(sqrt(d), 0.0, 1.0);
}

float cellularFbm(vec3 x, int cells) {
    return cellular(x * float(cells), cells) * 0.625 + cellular(x * float(2 * cells), 2 * cells) * 0.25
         + cellular(x * float(4 * cells), 4 * cells) * 0.125;
}

void main() {
    if (imageLoad(cloud_flags_img, ivec2(0)).r != 0u) {
        return;
    }
    for (int k = 0; k < 64; k++) {
        ivec3 texel = ivec3(gl_GlobalInvocationID) * 4 + ivec3(k & 3, (k >> 2) & 3, k >> 4);
        if (any(greaterThanEqual(texel, ivec3(129)))) {
            continue;
        }
        vec3 x = vec3(texel % 128) / 128.0;
        float billows = valueNoise(x * 8.0, 8) * 0.5714 + valueNoise(x * 16.0, 16) * 0.2857
                      + valueNoise(x * 32.0, 32) * 0.1429;
        billows += (cellular(x * 8.0, 8) - 0.5) * 0.15;
        imageStore(cloud_noise_img, texel,
            vec4(clamp(billows, 0.0, 1.0), cellularFbm(x, 16), cellularFbm(x, 32), cellularFbm(x, 64)));
    }
}
#else
void main() {}
#endif
