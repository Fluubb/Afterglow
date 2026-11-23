#version 430 compatibility
// Finds the land the camera sees for the ground map under Cumulus clouds (lib/clouds/ground.glsl), just before
// composite: one pixel of each 4x4 block of the screen a frame, a different one each frame, taken back to the world and
// its height put in its column of cloud_view_img, the highest winning; the cloudground pass takes it in next frame. At a low sun
// the shadow map misses the ground in the mountains' lee, which the low mountain cloud needs. It runs after the water
// is drawn, so a lake's surface is the ground here too, not its floor. Runs only where Cumulus has its ground map.
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/ground.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
// A quarter of the screen each way.
const vec2 workGroupsRender = vec2(0.25, 0.25);

#ifdef CLOUD_GROUND
uniform sampler2D depthtex0;
layout (r32ui) uniform uimage2D cloud_view_img;

void main() {
    ivec2 size = textureSize(depthtex0, 0);
    ivec2 pixel = ivec2(gl_GlobalInvocationID.xy) * 4 + ivec2(frameCounter & 3, (frameCounter >> 2) & 3);
    if (any(greaterThanEqual(pixel, size))) {
        return;
    }
    float depth = texelFetch(depthtex0, pixel, 0).r;
    if (depth >= 1.0) {
        return;
    }
    vec4 view = gbufferProjectionInverse * vec4(vec3((vec2(pixel) + 0.5) / vec2(size), depth) * 2.0 - 1.0, 1.0);
    vec3 land = cameraPosition + mat3(gbufferModelViewInverse) * (view.xyz / view.w);
    // Only columns the map holds this frame, without one from the far side taking their texel.
    ivec2 column = ivec2(floor(land.xz / CLOUD_GROUND_CELL));
    ivec2 texel = cloudGroundTexel(land.xz);
    if (land.y >= cloudAltitude() - 160.0 && cloudGroundColumn(texel) == column) {
        imageAtomicMax(cloud_view_img, texel, uint(max(floor(land.y) + 65.0, 1.0)));
    }
}
#else
void main() {}
#endif
