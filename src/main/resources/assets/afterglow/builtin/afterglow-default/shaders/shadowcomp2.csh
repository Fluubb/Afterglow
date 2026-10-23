#version 430 compatibility
// Finds the ground under Cumulus clouds near the player (lib/clouds/ground.glsl) from the shadow map: every texel of
// a 512 x 512 grid over it is taken back to the world point the sun's light first met there, and that point's height
// goes into its column of cloud_ground_img, the highest one winning. It also marks Cumulus's noise volume as baked
// (shadowcomp1), in a program of its own after the barrier between them, so no part of the bake sees the mark early.
#define CLOUD_GROUND_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/distort.glsl"
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/ground.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
// 512 / 8 each way.
const ivec3 workGroups = ivec3(64, 64, 1);

#ifdef CUMULUS_NOISE_3D
uniform uimage2D cloud_flags_img;
#endif
#ifdef CLOUD_GROUND
uniform uimage2D cloud_ground_img;
// With the water in it: a lake's surface is the ground the low mountain cloud lies over, not its floor.
uniform sampler2D shadowtex0;
uniform mat4 shadowProjectionInverse;
uniform mat4 shadowModelViewInverse;

// distortShadow undone: from where a point lands in the shadow map back to where it is in the light's clip space.
vec2 undistortShadow(vec2 q) {
    return q * 0.15 / (1.0 - 0.85 * length(q));
}
#endif

void main() {
#ifdef CUMULUS_NOISE_3D
    if (gl_GlobalInvocationID.xy == uvec2(0u)) {
        imageStore(cloud_flags_img, ivec2(0), uvec4(1u));
    }
#endif
#ifdef CLOUD_GROUND
    ivec2 texel = ivec2(gl_GlobalInvocationID.xy) * (shadowMapResolution / 512);
    float depth = texelFetch(shadowtex0, texel, 0).r;
    if (depth >= 0.9999) {
        return;
    }
    vec2 q = (vec2(texel) + 0.5) / float(shadowMapResolution) * 2.0 - 1.0;
    vec4 clip = vec4(undistortShadow(q), (depth * 2.0 - 1.0) / SHADOW_Z_SCALE, 1.0);
    vec4 view = shadowProjectionInverse * clip;
    vec3 rel = (shadowModelViewInverse * vec4(view.xyz / view.w, 1.0)).xyz;
    vec3 world = rel + cameraPosition;
    // Only what could reach the clouds or the low mountain cloud below them (lib/clouds/mountain.glsl), and only
    // columns the map holds without a far one taking their texel.
    if (world.y < cloudAltitude() - 160.0
        || cloudGroundColumn(cloudGroundTexel(world.xz)) != ivec2(floor(world.xz / CLOUD_GROUND_CELL))) {
        return;
    }
    imageAtomicMax(cloud_ground_img, cloudGroundTexel(world.xz), uint(max(floor(world.y) + 65.0, 1.0)));
#endif
}
