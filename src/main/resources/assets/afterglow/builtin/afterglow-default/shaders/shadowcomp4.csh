#version 430 compatibility
// The Cumulus clusters as the clouds read them (lib/clouds/clusters.glsl): what shadowcomp3 left in each cell of
// cloud_cluster_own_img, with the share of themselves the giants round it lend it (clusterLent: Giant Form's wider
// giants), into cloud_cluster_now_img. A program of its own, after the barrier, so every cell reads its neighbours as
// shadowcomp3 left them this frame. Runs where shadowcomp3 does; see shaders.properties.
#define CLUSTER_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/clusters.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
// CLUSTER_SIZE / 8 each way.
const ivec3 workGroups = ivec3(8, 8, 1);

#ifdef CLOUD_CLUSTERS
void main() {
    ivec2 window = ivec2(gl_GlobalInvocationID.xy);
    imageStore(cloud_cluster_now_img, window, clusterLent(window, imageLoad(cloud_cluster_own_img, window)));
}
#else
void main() {}
#endif
