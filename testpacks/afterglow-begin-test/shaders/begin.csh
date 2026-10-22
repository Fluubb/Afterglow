#version 430
// Counts frames: see shaders.properties.
layout(local_size_x = 1, local_size_y = 1, local_size_z = 1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
layout(r32ui) uniform uimage3D count_img;

void main() {
    uint frames = imageLoad(count_img, ivec3(0)).r;
    imageStore(count_img, ivec3(0), uvec4(frames + 1u));
}
