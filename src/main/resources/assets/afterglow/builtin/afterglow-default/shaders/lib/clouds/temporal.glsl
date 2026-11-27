#ifndef CLOUDS_TEMPORAL_GLSL
#define CLOUDS_TEMPORAL_GLSL
// Cumulus at low resolution (CLOUD_LOWRES, lib/settings.glsl), built up over frames. Each texel of the low-resolution
// images covers a CLOUD_STEP x CLOUD_STEP block of the screen's pixels. deferred1_a and deferred1_b below are now
// Afterglow's cloudmarch pass (march and history); their GLSL is kept in src/passfixtures/cloudmarch in Afterglow's
// source, which the pass is proven against.
//   deferred1_a marches one pixel of each block a frame, a different one each frame, into cloud_raw_img (premultiplied
//               colour, cover in alpha) and cloud_rawd_img (how far off that cloud is, in blocks: 1e6 where there is
//               none, -1 where the land covers the whole block nearer than the cloud layer, so the march saw nothing
//               of the clouds there);
//   deferred1_b blends that into the history kept from last frame, taken to where it is on screen now, into
//               cloud_hist0_img and cloud_histd0_img on even frames and cloud_hist1_img and cloud_histd1_img on odd
//               ones (colour and distance as in the raw images: 1e6 for none, -1 where land covers the block, whose
//               colour is kept only to take up again when the land moves off and is never shown);
//   deferred1 and composite lay the history over the scene, leaving out cloud farther away than what a pixel shows.
// None of the images is cleared, and they follow the level's size (Render Scale), not the window's.
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/temporal.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.

// The order the pixels of a block are marched in, one a frame: a 4 x 4 Bayer pattern, whose first four steps, halved,
// are the 2 x 2 one.
const ivec2 CLOUD_BAYER[16] = ivec2[16](ivec2(0, 0), ivec2(2, 2), ivec2(2, 0), ivec2(0, 2), ivec2(1, 1), ivec2(3, 3),
    ivec2(3, 1), ivec2(1, 3), ivec2(1, 0), ivec2(3, 2), ivec2(3, 0), ivec2(1, 2), ivec2(0, 1), ivec2(2, 3), ivec2(2, 1),
    ivec2(0, 3));

// How much of this frame's march goes into the history: less at Quarter, which takes sixteen frames to visit a block.
#if CLOUD_RESOLUTION == 1
const float CLOUD_HISTORY_WEIGHT = 0.07;
#else
const float CLOUD_HISTORY_WEIGHT = 0.12;
#endif

// The history this frame's deferred1_b writes and deferred1 reads; last frame's is the other one.
int cloudHistoryIndex() {
    return frameCounter & 1;
}

// The screen (the level, under Render Scale) in pixels.
vec2 cloudScreenSize() {
    return vec2(viewWidth, viewHeight);
}

// The pixel a low-resolution texel marches this frame.
ivec2 cloudJitterPixel(ivec2 lowTexel) {
#if CLOUD_RESOLUTION == 1
    ivec2 o = CLOUD_BAYER[frameCounter & 15];
#elif CLOUD_RESOLUTION == 2
    ivec2 o = CLOUD_BAYER[frameCounter & 3] / 2;
#else
    ivec2 o = ivec2(0);
#endif
    return min(lowTexel * CLOUD_STEP + o, ivec2(cloudScreenSize()) - 1);
}

// Where in that pixel the ray goes through, from its corner: the middle; at Full, a quarter pixel off it each way in
// turn, so the history still gathers the pixel's whole width.
vec2 cloudJitterOffset() {
#if CLOUD_RESOLUTION == 3
    return vec2(0.5) + (vec2(CLOUD_BAYER[frameCounter & 3] / 2) - 0.5) * 0.5;
#else
    return vec2(0.5);
#endif
}

// The screen position (0 to 1) of the middle of a low-resolution texel's block.
vec2 cloudLowUv(ivec2 lowTexel) {
    return (vec2(lowTexel) + 0.5) * float(CLOUD_STEP) / cloudScreenSize();
}

// Where a screen position falls among the low-resolution texels, with their middles at whole numbers.
vec2 cloudLowCoord(vec2 uv) {
    return uv * cloudScreenSize() / float(CLOUD_STEP) - 0.5;
}

// Whether a distance from the images is a cloud's: not none (1e6), not covered (-1), and not a history never written
// (0). Land nearer than the Cumulus layer is covered, unless the low mountain cloud could lie in front of it
// (lib/clouds/mountain.glsl): then a frame that found none of it records none, so the history builds the band up.
bool cloudHasDistance(float d) {
    return d > 0.0 && d < 1e5;
}

// Whether the march of a low-resolution texel goes on past the land in its block, whose farthest pixel has depth
// landDepth (below 1), so that deferred2 can lay the clouds behind the land over the share of it the haze and the
// edge of the loaded world hide (cloudsBehindLand): where the eye is below the clouds, every cloud along the ray
// through the middle of the block lies beyond its land, and at least threshold of it would show them. The march asks
// with 0.01, as deferred2 does, and the history with half that, so the two never disagree about a block the march
// went past: the history holds its clouds' distances beyond the land instead of in front of it.
bool cloudMarchPastLand(ivec2 lowTexel, float landDepth, float threshold) {
    vec4 land = gbufferProjectionInverse * vec4(vec3(cloudLowUv(lowTexel), landDepth) * 2.0 - 1.0, 1.0);
    vec3 viewPos = land.xyz / land.w;
    float d = length(viewPos);
    vec3 worldRay = mat3(gbufferModelViewInverse) * viewPos;
    if (cameraPosition.y >= cloudAltitude() || worldRay.y <= 0.0
        || shellHits(cameraPosition.y, worldRay.y / d, cloudAltitude()).x < d) {
        return false;
    }
    float edge = worldEdgeFade(worldRay);
    return edge + backdropHazeLean(viewPos, worldRay, d, edge) >= threshold;
}

uniform mat4 gbufferPreviousModelView;
uniform mat4 gbufferPreviousProjection;
uniform vec3 previousCameraPosition;

// The screen position (0 to 1) a world point had last frame; (-1, -1) if it was behind the eye.
vec2 cloudPreviousUv(vec3 worldPos) {
    vec4 clip = gbufferPreviousProjection * (gbufferPreviousModelView * vec4(worldPos - previousCameraPosition, 1.0));
    return clip.w > 0.0 ? clip.xy / clip.w * 0.5 + 0.5 : vec2(-1.0);
}

#ifdef CLOUDS_FROM_HISTORY
uniform sampler2D cloud_hist0_sampler;
uniform sampler2D cloud_hist1_sampler;
uniform sampler2D cloud_histd0_sampler;
uniform sampler2D cloud_histd1_sampler;

// The clouds at a screen position (0 to 1) nearer than sceneDistance, from this frame's history: premultiplied colour,
// cover in alpha, as cloudsTo gives them. The four texels round it are blended as a bilinear read would, leaving out
// any whose cloud lies farther than what the pixel shows (a texel by a hill's edge holds the clouds behind it) and any
// the land covers. A texel with no cloud holds nothing that could lie in front, so it counts wherever it is. If every texel is left out
// there is no cloud in front of the pixel.
vec4 cloudsUpsampled(vec2 uv, float sceneDistance) {
    bool even = cloudHistoryIndex() == 0;
    ivec2 size = textureSize(cloud_hist0_sampler, 0);
    vec2 q = cloudLowCoord(uv);
    ivec2 base = ivec2(floor(q));
    vec2 f = q - vec2(base);
    vec4 sum = vec4(0.0);
    float weights = 0.0;
    for (int k = 0; k < 4; k++) {
        ivec2 o = ivec2(k & 1, k >> 1);
        ivec2 t = clamp(base + o, ivec2(0), size - 1);
        float d = even ? texelFetch(cloud_histd0_sampler, t, 0).r : texelFetch(cloud_histd1_sampler, t, 0).r;
        if (d < 0.0 || (cloudHasDistance(d) && d > sceneDistance + 2.0)) {
            continue;
        }
        float w = (o.x == 1 ? f.x : 1.0 - f.x) * (o.y == 1 ? f.y : 1.0 - f.y);
        sum += (even ? texelFetch(cloud_hist0_sampler, t, 0) : texelFetch(cloud_hist1_sampler, t, 0)) * w;
        weights += w;
    }
    return weights > 1e-5 ? sum / weights : vec4(0.0);
}

// The clouds at a screen position (0 to 1) behind land sceneDistance away, from this frame's history, where the march
// went on past the land (cloudMarchPastLand): the four texels round it blended as cloudsUpsampled does, leaving out any
// covered and any whose cloud lies in front of the land.
vec4 cloudsUpsampledBehind(vec2 uv, float sceneDistance) {
    bool even = cloudHistoryIndex() == 0;
    ivec2 size = textureSize(cloud_hist0_sampler, 0);
    vec2 q = cloudLowCoord(uv);
    ivec2 base = ivec2(floor(q));
    vec2 f = q - vec2(base);
    vec4 sum = vec4(0.0);
    float weights = 0.0;
    for (int k = 0; k < 4; k++) {
        ivec2 o = ivec2(k & 1, k >> 1);
        ivec2 t = clamp(base + o, ivec2(0), size - 1);
        float d = even ? texelFetch(cloud_histd0_sampler, t, 0).r : texelFetch(cloud_histd1_sampler, t, 0).r;
        if (d < 0.0 || (cloudHasDistance(d) && d <= sceneDistance)) {
            continue;
        }
        float w = (o.x == 1 ? f.x : 1.0 - f.x) * (o.y == 1 ? f.y : 1.0 - f.y);
        sum += (even ? texelFetch(cloud_hist0_sampler, t, 0) : texelFetch(cloud_hist1_sampler, t, 0)) * w;
        weights += w;
    }
    return weights > 1e-5 ? sum / weights : vec4(0.0);
}
#endif
#endif
