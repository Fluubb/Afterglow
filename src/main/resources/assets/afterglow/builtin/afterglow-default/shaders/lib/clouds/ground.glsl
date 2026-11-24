#ifndef CLOUDS_GROUND_GLSL
#define CLOUDS_GROUND_GLSL
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/ground.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.
// The ground under the clouds near the player, so Cumulus clouds part round mountains and tall builds that reach into
// them instead of swallowing them. shadowcomp2 finds it again every frame from the shadow map: each texel of
// cloud_ground_img holds the highest block top the shadow map saw in its 4x4 columns, plus 64 (0: nothing seen). The
// texels wrap round the world (column modulo the map's size), so the map covers 256 blocks each way round the camera
// (past the shadow map's reach, the land the camera sees fills it in), far enough for the low mountain cloud.
// Afterglow's cloudground pass (src/main/passes/cloudground in Afterglow's source; it replaced shadowcomp3 to 7) then
// holds it from frame to frame in cloud_held_img (a top rises at once and sinks over a few seconds, so the shadow map
// moving does not make it flicker), widens each top by the gap's reach, and softens it into cloud_smooth_img, which
// the clouds read. Its sizes and steps below must stay as the pass has them.
// Defined only with CLOUD_GROUND (lib/settings.glsl). Needs GLSL 430.
#ifdef CLOUD_GROUND
// Texels each way, and blocks to a texel.
const float CLOUD_GROUND_SIZE = 128.0;
const float CLOUD_GROUND_CELL = 4.0;
// How far round the camera the map holds each column, in blocks: half its repeat. A column further out shares its
// texel with one on the far side of the camera.
const float CLOUD_GROUND_HALF = CLOUD_GROUND_SIZE * CLOUD_GROUND_CELL * 0.5;

ivec2 cloudGroundTexel(vec2 xz) {
    return ivec2(mod(floor(xz / CLOUD_GROUND_CELL), CLOUD_GROUND_SIZE));
}

// The world column (in texels, four blocks each) that texel t of the map holds now: of all the columns sharing it,
// the one in the window round the camera.
ivec2 cloudGroundColumn(ivec2 t) {
    ivec2 start = ivec2(floor(cameraPosition.xz / CLOUD_GROUND_CELL)) - ivec2(int(CLOUD_GROUND_SIZE) / 2);
    return start + ((t - start) & (int(CLOUD_GROUND_SIZE) - 1));
}

#ifndef CLOUD_GROUND_WRITER
uniform sampler2D cloud_smooth_sampler;

// The softened ground's top at a world column, in blocks, filtered between texels by hand (the image is read clamped
// to its edge, and the map wraps round the world); far below everything where nothing was seen.
float cloudGroundSmooth(vec2 xz) {
    vec2 q = xz / CLOUD_GROUND_CELL - 0.5;
    ivec2 b = ivec2(floor(q));
    vec2 f = q - vec2(b);
    int m = int(CLOUD_GROUND_SIZE) - 1;
    float a = texelFetch(cloud_smooth_sampler, b & m, 0).r;
    float c = texelFetch(cloud_smooth_sampler, (b + ivec2(1, 0)) & m, 0).r;
    float d = texelFetch(cloud_smooth_sampler, (b + ivec2(0, 1)) & m, 0).r;
    float e = texelFetch(cloud_smooth_sampler, (b + ivec2(1, 1)) & m, 0).r;
    return mix(mix(a, c, f.x), mix(d, e, f.x), f.y);
}

// How much of the cloud at a world point is left by the ground round it: 1 in open air, falling to 0 against slopes
// and peaks that rise into the cloud. The gap reaches 4 to 20 blocks out from the ground (Cloud Wrap, agCloudWrap;
// the map is already widened by that much) and softens upward over 8 to 24 blocks, so the cloud hugs the slopes and
// closes again over the summit. ragged moves the gap's edge up or down by a few blocks, so it breaks into wisps. It
// fades out toward the edge of the map rather than stopping at it.
float cloudWrap(vec3 worldPos, float ragged) {
    if (agCloudWrap <= 0.0) {
        return 1.0;
    }
    float r = 4.0 + 8.0 * agCloudWrap;
    // Within r of the map's edge the widening could not see the ground beyond it.
    float reach = CLOUD_GROUND_HALF - r - 2.0;
    vec2 rel = worldPos.xz - cameraPosition.xz;
    float out_ = max(abs(rel.x), abs(rel.y));
    if (out_ > reach) {
        return 1.0;
    }
    float h = cloudGroundSmooth(worldPos.xz) + ragged;
    float keep = smoothstep(-2.0, 8.0 + 8.0 * agCloudWrap, worldPos.y - h);
    return mix(1.0, keep, 1.0 - smoothstep(reach - 20.0, reach, out_));
}
#endif
#endif
#endif
