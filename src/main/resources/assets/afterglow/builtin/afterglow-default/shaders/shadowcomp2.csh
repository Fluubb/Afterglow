#version 430 compatibility
// Marks Cumulus's noise volume as baked (shadowcomp1), once the bake has run: in a program of its own, after the
// barrier between them, so no part of the bake sees the mark early.
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"

layout (local_size_x = 1, local_size_y = 1, local_size_z = 1) in;
const ivec3 workGroups = ivec3(1, 1, 1);

#ifdef CUMULUS_NOISE_3D
uniform uimage2D cloud_flags_img;

void main() {
    imageStore(cloud_flags_img, ivec2(0), uvec4(1u));
}
#else
void main() {}
#endif
