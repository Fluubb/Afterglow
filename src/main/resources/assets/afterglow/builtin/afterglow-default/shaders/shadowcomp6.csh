#version 430 compatibility
// Softens the widened ground under Cumulus clouds across x (lib/clouds/ground.glsl), so the gap they part in has
// smooth sides instead of the map's four-block steps. shadowcomp7 does the same across z.
#define CLOUD_GROUND_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/ground.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
// 128 / 8 each way.
const ivec3 workGroups = ivec3(16, 16, 1);

#ifdef CLOUD_GROUND
layout (r32f) uniform image2D cloud_wrap_b_img;
layout (r32f) uniform image2D cloud_wrap_a_img;

void main() {
    ivec2 t = ivec2(gl_GlobalInvocationID.xy);
    ivec2 column = cloudGroundColumn(t);
    float sum = 0.0;
    float weights = 0.0;
    for (int k = -3; k <= 3; k++) {
        ivec2 n = (t + ivec2(1, 0) * k) & (int(CLOUD_GROUND_SIZE) - 1);
        // Across the map's edge the texel holds a column on the far side of the camera.
        if (cloudGroundColumn(n) == column + ivec2(1, 0) * k) {
            // A Gaussian 1.5 texels wide.
            float w = exp(-float(k * k) / 4.5);
            sum += imageLoad(cloud_wrap_b_img, n).r * w;
            weights += w;
        }
    }
    imageStore(cloud_wrap_a_img, t, vec4(sum / weights));
}
#else
void main() {}
#endif
