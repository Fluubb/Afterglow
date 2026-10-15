#version 430 compatibility
// Copies every voxel the shadow program stored into the second image, and notes whether the block atlas (a custom
// texture) can be read here.
layout (local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
const ivec3 workGroups = ivec3(8, 4, 8);
writeonly uniform uimage3D copy_img;
uniform usampler3D voxel_sampler;
uniform sampler2D textureAtlas;
layout(std430, binding = 0) buffer counter {
    uint faces;
    uint atlasInShadow;
    uint atlasInCompute;
} faceCount;

void main() {
    ivec3 p = ivec3(gl_GlobalInvocationID);
    imageStore(copy_img, p, texelFetch(voxel_sampler, p, 0));
    vec2 uv = (vec2(p.xz) + 0.5) / 64.0;
    atomicMax(faceCount.atlasInCompute, uint(dot(textureLod(textureAtlas, uv, 0.0).rgb, vec3(85.0))));
}
