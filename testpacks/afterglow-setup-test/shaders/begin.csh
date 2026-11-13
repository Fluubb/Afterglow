#version 430
// Starts the frame's count of prepare compute programs at nothing: see shaders.properties.
layout(local_size_x = 1, local_size_y = 1, local_size_z = 1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
layout(r32ui) uniform uimage3D state_img;

void main() {
    imageStore(state_img, ivec3(1, 0, 0), uvec4(0u));
}
