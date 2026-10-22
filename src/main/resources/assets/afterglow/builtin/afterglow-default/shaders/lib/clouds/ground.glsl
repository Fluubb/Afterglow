#ifndef CLOUDS_GROUND_GLSL
#define CLOUDS_GROUND_GLSL
// The ground under the clouds near the player, so Cumulus clouds part round mountains and tall builds that reach into
// them instead of swallowing them. shadowcomp2 finds it again every frame from the shadow map: each texel of
// cloud_ground_img holds the highest block top the shadow map saw in its 2x2 columns, plus 64 (0: nothing seen). The
// texels wrap round the world (column modulo the map's size), so the map covers 128 blocks each way round the camera,
// about as far as the shadow map reaches. Defined only with CLOUD_GROUND (lib/settings.glsl). Needs GLSL 430.
#ifdef CLOUD_GROUND
// Texels each way, and blocks to a texel.
const float CLOUD_GROUND_SIZE = 128.0;
const float CLOUD_GROUND_CELL = 2.0;
// How far round the camera the map holds each column, in blocks: half its repeat. A column further out shares its
// texel with one on the far side of the camera.
const float CLOUD_GROUND_HALF = CLOUD_GROUND_SIZE * CLOUD_GROUND_CELL * 0.5;

ivec2 cloudGroundTexel(vec2 xz) {
    return ivec2(mod(floor(xz / CLOUD_GROUND_CELL), CLOUD_GROUND_SIZE));
}

#ifndef CLOUD_GROUND_WRITER
uniform usampler2D cloud_ground_sampler;

// The ground's top at a world column, in blocks; far below everything where nothing was seen.
float cloudGroundAt(vec2 xz) {
    uint v = texelFetch(cloud_ground_sampler, cloudGroundTexel(xz), 0).r;
    return v == 0u ? -1e4 : float(v) - 64.0;
}

// How much of the cloud at a world point is left by the ground round it: 1 in open air, falling to 0 against slopes
// and peaks that rise into the cloud. The gap reaches 4 to 20 blocks out from the ground (Cloud Wrap, agCloudWrap)
// and softens upward over 8 to 24 blocks, so the cloud hugs the slopes and closes again over the summit. It fades out
// toward the edge of the map rather than stopping at it.
float cloudWrap(vec3 worldPos) {
    if (agCloudWrap <= 0.0) {
        return 1.0;
    }
    float r = 4.0 + 8.0 * agCloudWrap;
    // Every tap, r round the point, must land on a column the map holds.
    float reach = CLOUD_GROUND_HALF - r - 2.0;
    vec2 rel = worldPos.xz - cameraPosition.xz;
    float out_ = max(abs(rel.x), abs(rel.y));
    if (out_ > reach) {
        return 1.0;
    }
    vec2 xz = worldPos.xz;
    float h = max(max(cloudGroundAt(xz), cloudGroundAt(xz + vec2(r, 0.0))),
              max(max(cloudGroundAt(xz - vec2(r, 0.0)), cloudGroundAt(xz + vec2(0.0, r))), cloudGroundAt(xz - vec2(0.0, r))));
    float keep = smoothstep(-2.0, 8.0 + 8.0 * agCloudWrap, worldPos.y - h);
    return mix(1.0, keep, 1.0 - smoothstep(reach - 20.0, reach, out_));
}
#endif
#endif
#endif
