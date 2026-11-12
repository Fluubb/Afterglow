#version 430
// The second of the prepare pass's compute programs: 3 when it follows prepare.csh, see shaders.properties.
layout(local_size_x = 1, local_size_y = 1, local_size_z = 1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
layout(r32ui) uniform uimage3D state_img;

void main() {
    uint before = imageLoad(state_img, ivec3(1, 0, 0)).r;
    imageStore(state_img, ivec3(1, 0, 0), uvec4(before * 2u + 1u));
}
