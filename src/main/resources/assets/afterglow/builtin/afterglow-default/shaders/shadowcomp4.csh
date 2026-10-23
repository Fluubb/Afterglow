#version 430 compatibility
// Widens the held ground under Cumulus clouds (lib/clouds/ground.glsl) across x: each texel takes the highest top
// within the gap's reach (Cloud Wrap), so one read finds what the gap must clear. shadowcomp5 does the same across z.
#define CLOUD_GROUND_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/ground.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
// 128 / 8 each way.
const ivec3 workGroups = ivec3(16, 16, 1);

#ifdef CLOUD_GROUND
layout (rgba32f) uniform image2D cloud_held_img;
layout (r32f) uniform image2D cloud_wrap_a_img;

void main() {
    ivec2 t = ivec2(gl_GlobalInvocationID.xy);
    ivec2 column = cloudGroundColumn(t);
    // The gap's reach, in texels, rounded up.
    int reach = int(ceil((4.0 + 8.0 * agCloudWrap) / CLOUD_GROUND_CELL));
    float top = imageLoad(cloud_held_img, t).r;
    for (int k = -reach; k <= reach; k++) {
        ivec2 n = (t + ivec2(1, 0) * k) & (int(CLOUD_GROUND_SIZE) - 1);
        // Across the map's edge the texel holds a column on the far side of the camera.
        if (cloudGroundColumn(n) == column + ivec2(1, 0) * k) {
            top = max(top, imageLoad(cloud_held_img, n).r);
        }
    }
    imageStore(cloud_wrap_a_img, t, vec4(top));
}
#else
void main() {}
#endif
