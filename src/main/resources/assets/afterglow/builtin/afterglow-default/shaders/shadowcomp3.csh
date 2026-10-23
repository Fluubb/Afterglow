#version 430 compatibility
// Holds the ground under Cumulus clouds (lib/clouds/ground.glsl) from frame to frame: this frame's scatter
// (cloud_ground_img, from shadowcomp2) goes into cloud_held_img, where a top that rises is taken at once and one that
// sinks or is no longer seen eases down over about three seconds. The land the camera saw (cloud_view_img, from
// composite_a) is taken in too, where the shadow map misses it. The shadow map moving with the camera and the sun
// sees a column one frame and misses it the next; held, the gap the clouds part round stays still. Each texel also
// keeps which world column it holds (g, b, a half more, so a new image's zeros never pass for column 0), and starts
// again from this frame's when the window moves it to another.
#define CLOUD_GROUND_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/ground.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
// 128 / 8 each way.
const ivec3 workGroups = ivec3(16, 16, 1);

#ifdef CLOUD_GROUND
layout (r32ui) uniform uimage2D cloud_ground_img;
layout (rgba32f) uniform image2D cloud_held_img;
layout (r32ui) uniform uimage2D cloud_view_img;

void main() {
    ivec2 t = ivec2(gl_GlobalInvocationID.xy);
    ivec2 column = cloudGroundColumn(t);
    // What the shadow map saw this frame, and what the camera saw last frame (taken, and emptied for the next).
    uint v = max(imageLoad(cloud_ground_img, t).r, imageLoad(cloud_view_img, t).r);
    imageStore(cloud_view_img, t, uvec4(0u));
    // Nothing seen: well below any cloud (the blur after mixes this in, so not so far below that it swamps a peak).
    float seen = v == 0u ? -200.0 : float(v) - 64.0;
    vec4 held = imageLoad(cloud_held_img, t);
    float h;
    vec2 stamp = vec2(column) + 0.5;
    if (held.g != stamp.x || held.b != stamp.y || seen > held.r) {
        h = seen;
    } else {
        h = mix(held.r, seen, 1.0 - exp(-frameTime / 3.0));
    }
    imageStore(cloud_held_img, t, vec4(h, stamp, 0.0));
}
#else
void main() {}
#endif
