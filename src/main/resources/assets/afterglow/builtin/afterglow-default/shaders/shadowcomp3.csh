#version 430 compatibility
// Keeps the Cumulus clusters (lib/clouds/clusters.glsl): once a frame every cell of the window round the camera is
// aged, dies when its life is over, tries a birth when its wait is over, and is seeded when it is new to the window
// or the clock has jumped; what each cell is at this moment goes into cloud_cluster_own_img, which shadowcomp4 lends
// the giants' neighbours from into cloud_cluster_now_img, for the clouds to read.
// Runs only where the pack's images can be bound and Cumulus is drawn; see shaders.properties.
#define CLUSTER_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/clusters.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
// CLUSTER_SIZE / 8 each way.
const ivec3 workGroups = ivec3(8, 8, 1);

#ifdef CLOUD_CLUSTERS
// How long an empty cell waits before it tries a birth again, in seconds.
float clusterWait(vec2 cell, float now) {
    return 60.0 + 120.0 * clusterHash(cell, now + 7.9);
}

void main() {
    ivec2 window = ivec2(gl_GlobalInvocationID.xy);
    vec2 cell = clusterBase() + vec2(window);
    ivec2 texel = clusterTexel(cell);
    float stamp = clusterStamp(cell);
    float now = cloudTime();
    // r birth (or the next try), g life (0: empty), b last updated, a stamp.
    vec4 state = imageLoad(cloud_cluster_img, texel);
    vec4 kind = imageLoad(cloud_cluster_kind_img, texel);
    float since = now - state.b;
    if (state.a != stamp || since < 0.0 || since > 20.0) {
        // New to the window (or to the pack: a new image holds no cell), or the clock has jumped: a cluster by the
        // rules of this moment, at a random point of its life, so the sky is full and mixed from the first frame.
        float life;
        clusterBirth(cell, now, now, life, kind);
        state.rg = life > 0.0 ? vec2(now - clusterHash(cell, now + 9.7) * life, life)
                              : vec2(now + 180.0 * clusterHash(cell, now + 9.7), 0.0);
    } else if (state.g <= 0.0) {
        if (now >= state.r) {
            float life;
            clusterBirth(cell, now, now, life, kind);
            state.rg = life > 0.0 ? vec2(now, life) : vec2(now + clusterWait(cell, now), 0.0);
        }
    } else if (now - state.r >= state.g) {
        // Its life is over: the cell lies empty for a while.
        state.rg = vec2(now + clusterWait(cell, now), 0.0);
    }
    state.ba = vec2(now, stamp);
    imageStore(cloud_cluster_img, texel, state);
    imageStore(cloud_cluster_kind_img, texel, kind);
    vec4 drawn = vec4(0.0, 0.0, 0.0, 1.0);
    if (state.g > 0.0) {
        vec2 grown = clusterEnvelope(now - state.r, state.g);
        // The size goes in weighted by the towers, so a read blended across cells can take the towers' own size
        // back out (clusterAt) instead of a size sloping away to the empty cells round it.
        drawn = vec4(kind.r, kind.g * grown.x, kind.r * kind.b, kind.a * grown.y);
        // In the evening the near clouds that are not giants flatten and spread (Cloud Day Cycle).
        float near = clusterNearShare(length(clusterCentre(cell) - cameraPosition.xz));
        float c = clusterEveningCollapse(float(worldTime)) * agCloudMix.z * near * step(kind.b, 1.5);
        drawn.a *= mix(1.0, 0.6, c);
        drawn.g = min(drawn.g + 0.08 * c * grown.x, 1.0);
    }
    imageStore(cloud_cluster_own_img, window, drawn);
}
#else
void main() {}
#endif
