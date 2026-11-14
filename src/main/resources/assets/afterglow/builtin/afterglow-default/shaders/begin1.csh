#version 430 compatibility
// Lists the lights of the block copy (lib/blocklight.glsl) by region, for sharp block-light shadows
// (lib/blockshadows.glsl): one work group per 8x8x8 region, which keeps up to four of its light-giving cells, the
// brightest first, in its texel of light_list_img. Runs after begin, with BLOCK_SHADOWS only.
#define LIGHT_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/blockshadows.glsl"

layout(local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
// LIGHT_SIZE / 8 each way: one group per region.
#if LIGHT_RANGE == 64
const ivec3 workGroups = ivec3(8, 8, 8);
#elif LIGHT_RANGE == 96
const ivec3 workGroups = ivec3(12, 8, 12);
#elif LIGHT_RANGE == 192
const ivec3 workGroups = ivec3(24, 12, 24);
#else
const ivec3 workGroups = ivec3(16, 12, 16);
#endif

layout(rgba32ui) uniform uimage3D light_list_img;

shared uint best[4];
shared bool groupKnown;

void main() {
    if (gl_LocalInvocationIndex < 4u) {
        best[gl_LocalInvocationIndex] = 0u;
    }
    if (gl_LocalInvocationIndex == 0u) {
        groupKnown = cellKnown(cellOf(ivec3(gl_WorkGroupID) * 8, windowStart(cameraPositionInt)));
    }
    barrier();
    if (!groupKnown) {
        if (gl_LocalInvocationIndex == 0u) {
            imageStore(light_list_img, ivec3(gl_WorkGroupID), uvec4(0u));
        }
        return;
    }
    ivec3 texel = ivec3(gl_GlobalInvocationID);
    uint block = texelFetch(blocks_sampler, texel, 0).r;
    uint emission = (block >> 8) & 0xFu;
    if (emission > 0u) {
        // Brightest first, then by place: emission in the top bits, so the largest keys win the four places.
        uint entry = blockLightEntry(ivec3(gl_LocalInvocationID), emission, block & 0xFFu);
        for (int i = 0; i < 4; i++) {
            uint was = atomicMax(best[i], entry);
            if (was == 0u || was == entry) {
                break;
            }
            // A brighter entry took this place: carry the one it pushed out to the next.
            entry = min(was, entry);
        }
    }
    barrier();
    if (gl_LocalInvocationIndex == 0u) {
        imageStore(light_list_img, ivec3(gl_WorkGroupID), uvec4(best[0], best[1], best[2], best[3]));
    }
}
