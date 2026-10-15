#version 430 compatibility
// Copies every voxel the shadow program stored into the second image.
layout (local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
const ivec3 workGroups = ivec3(8, 4, 8);
writeonly uniform uimage3D copy_img;
uniform usampler3D voxel_sampler;

void main() {
    ivec3 p = ivec3(gl_GlobalInvocationID);
    imageStore(copy_img, p, texelFetch(voxel_sampler, p, 0));
}
