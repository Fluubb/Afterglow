#version 430
// Counts how often setup has run: see shaders.properties.
layout(local_size_x = 1, local_size_y = 1, local_size_z = 1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
layout(r32ui) uniform uimage3D state_img;

void main() {
    uint runs = imageLoad(state_img, ivec3(0)).r;
    imageStore(state_img, ivec3(0), uvec4(runs + 1u));
}
