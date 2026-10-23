#version 430 compatibility
// Gathers, for each 8x8x8 region of the block copy, the four lights that can shine most strongly somewhere inside it,
// from begin1's lists of its own and the 26 regions around (lib/blockshadows.glsl): a surface then reads one texel
// of light_near_img instead of 27 lists. Runs after begin1, with BLOCK_SHADOWS only.
#define LIGHT_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/blockshadows.glsl"

layout(local_size_x = 4, local_size_y = 4, local_size_z = 4) in;
// LIGHT_SIZE / 32 each way: one invocation per region.
#if LIGHT_RANGE == 64
const ivec3 workGroups = ivec3(2, 2, 2);
#elif LIGHT_RANGE == 96
const ivec3 workGroups = ivec3(3, 2, 3);
#elif LIGHT_RANGE == 192
const ivec3 workGroups = ivec3(6, 3, 6);
#else
const ivec3 workGroups = ivec3(4, 3, 4);
#endif

layout(rgba32ui) uniform uimage3D light_list_img;
layout(rgba32ui) uniform uimage3D light_near_img;

void main() {
    ivec3 texel = ivec3(gl_GlobalInvocationID);
    ivec3 start = windowStart(cameraPositionInt);
    // Regions line up with texels as cells do: the window starts on a section.
    ivec3 origin = cellOf(texel * 8, start);
    uint best[4] = uint[4](0u, 0u, 0u, 0u);
    float bestWeight[4] = float[4](0.0, 0.0, 0.0, 0.0);
    for (int r = 0; r < 27; r++) {
        ivec3 offset = ivec3(r % 3, (r / 3) % 3, r / 9) - 1;
        ivec3 from = origin + offset * 8;
        if (!inWindow(from, start)) {
            continue;
        }
        uvec4 list = imageLoad(light_list_img, positiveMod((origin >> 3) + offset, LIGHT_SIZE / 8));
        for (int j = 0; j < 4; j++) {
            uint entry = list[j];
            if (entry == 0u) {
                break;
            }
            ivec3 local = offset * 8 + ivec3(int(entry & 7u), int((entry >> 3) & 7u), int((entry >> 6) & 7u));
            // The most it gives anywhere in this region: its level less its distance to the region's nearest point.
            vec3 gap = max(max(vec3(0.0) - vec3(local), vec3(local) - vec3(7.0)), vec3(0.0));
            float w = float(entry >> 28) / 15.0 - length(gap) / 15.0;
            int weakest = 0;
            for (int k = 1; k < 4; k++) {
                if (bestWeight[k] < bestWeight[weakest]) {
                    weakest = k;
                }
            }
            if (w > bestWeight[weakest]) {
                best[weakest] = nearLightEntry(local, entry >> 28);
                bestWeight[weakest] = w;
            }
        }
    }
    imageStore(light_near_img, texel, uvec4(best[0], best[1], best[2], best[3]));
}
