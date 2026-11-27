#version 430 compatibility
// Builds Cumulus clouds up over frames (lib/clouds/temporal.glsl), after deferred1_a's march and before deferred1 lays
// them over the scene. Each texel takes last frame's history from where its cloud was on screen then, held to what
// this frame's march found round it (so nothing the clouds no longer show trails behind), and blends a little of this
// frame's march in. The history starts again from the march when its place was off screen or the camera jumped.
// Copied line for line into Afterglow's native cloudmarch pass (history in src/main/passes/cloudmarch/cloudmarch.slang).
#define CLOUD_HISTORY_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;

#ifdef CLOUD_LOWRES
// CLOUD_SCALE of the screen each way, written out: Afterglow reads the numbers before macros are expanded.
#if CLOUD_RESOLUTION == 1
const vec2 workGroupsRender = vec2(0.25, 0.25);
#elif CLOUD_RESOLUTION == 3
const vec2 workGroupsRender = vec2(1.0, 1.0);
#else
const vec2 workGroupsRender = vec2(0.5, 0.5);
#endif
// Where the clouds are and the haze over land, for cloudMarchPastLand.
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/temporal.glsl"

layout (rgba16f) uniform image2D cloud_raw_img;
layout (r32f) uniform image2D cloud_rawd_img;
layout (rgba16f) uniform image2D cloud_hist0_img;
layout (rgba16f) uniform image2D cloud_hist1_img;
layout (r32f) uniform image2D cloud_histd0_img;
layout (r32f) uniform image2D cloud_histd1_img;
uniform sampler2D depthtex0;
// Last frame's history, read between texels.
uniform sampler2D cloud_hist0_sampler;
uniform sampler2D cloud_hist1_sampler;
uniform sampler2D cloud_histd0_sampler;
uniform sampler2D cloud_histd1_sampler;

void main() {
    ivec2 texel = ivec2(gl_GlobalInvocationID.xy);
    ivec2 size = imageSize(cloud_raw_img);
    if (any(greaterThanEqual(texel, size))) {
        return;
    }
    vec4 current = imageLoad(cloud_raw_img, texel);
    float currentD = imageLoad(cloud_rawd_img, texel).r;
    // What this frame's march found round the texel, where it saw the clouds: the least and most of each channel, and
    // the nearest and farthest cloud.
    vec4 lo = vec4(1e9);
    vec4 hi = vec4(-1e9);
    float nearest = 1e6;
    float farthest = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            ivec2 t = clamp(texel + ivec2(x, y), ivec2(0), size - 1);
            float d = imageLoad(cloud_rawd_img, t).r;
            if (d < 0.0) {
                continue;
            }
            vec4 c = imageLoad(cloud_raw_img, t);
            lo = min(lo, c);
            hi = max(hi, c);
            nearest = min(nearest, d);
            if (cloudHasDistance(d)) {
                farthest = max(farthest, d);
            }
        }
    }

    // Where this texel's cloud was last frame: taken at its own distance, else the nearest round it, else far off.
    float reach = cloudHasDistance(currentD) ? currentD : (cloudHasDistance(nearest) ? nearest : 1e4);
    vec4 view = gbufferProjectionInverse * vec4(vec3(cloudLowUv(texel), 1.0) * 2.0 - 1.0, 1.0);
    vec3 dir = normalize(mat3(gbufferModelViewInverse) * (view.xyz / view.w));
    vec2 before = cloudPreviousUv(cameraPosition + dir * reach);
    bool reset = any(lessThan(before, vec2(0.0))) || any(greaterThan(before, vec2(1.0)))
        || distance(cameraPosition, previousCameraPosition) > 32.0;
    vec2 q = cloudLowCoord(before);
    vec2 at = (q + 0.5) / vec2(size);
    ivec2 nearestTexel = clamp(ivec2(floor(q + 0.5)), ivec2(0), size - 1);
    bool even = cloudHistoryIndex() == 0;
    vec4 history = even ? textureLod(cloud_hist1_sampler, at, 0.0) : textureLod(cloud_hist0_sampler, at, 0.0);
    float historyD = even ? texelFetch(cloud_histd1_sampler, nearestTexel, 0).r
                          : texelFetch(cloud_histd0_sampler, nearestTexel, 0).r;
    if (any(isnan(history)) || any(isinf(history))) {
        reset = true;
    }
    // The history's distance is held to what the march found round the texel too, as its colour is. Moving, a texel
    // below a ridge takes its history from beside the ridge, where the cloud seen lies far beyond it, and that
    // distance would keep coming back: deferred1 would take the cloud for one behind the ridge and lay none over it.
    if (cloudHasDistance(historyD) && cloudHasDistance(nearest)) {
        historyD = clamp(historyD, nearest, farthest);
    }

    vec4 result;
    float resultD;
    if (currentD < 0.0) {
        // Land covers the block: nothing new of the clouds here. Keep what the history holds, to take up again when
        // the land moves off it, but marked covered (-1), so deferred1 never lays it over a pixel: it may be stale, or
        // cloud spread into it from beside by the read between texels.
        result = reset ? vec4(0.0) : history;
        resultD = -1.0;
    } else {
        float w = reset ? 1.0 : CLOUD_HISTORY_WEIGHT;
        history = clamp(history, lo, hi);
        result = mix(history, current, w);
        // The distance, weighted by how much of the cloud each brings; where neither knows one (a history raised by
        // the clamp), the nearest cloud round the texel.
        float hd = cloudHasDistance(historyD) ? historyD : currentD;
        float cd = cloudHasDistance(currentD) ? currentD : hd;
        float ha = history.a * (1.0 - w);
        float ca = current.a * w;
        if (result.a <= 1e-3) {
            resultD = 1e6;
        } else if (ha + ca > 1e-4 && cloudHasDistance(hd)) {
            resultD = (ha * hd + ca * cd) / (ha + ca);
        } else {
            resultD = nearest;
        }
        // Over land, the cloud lies in front of it: a distance beyond the farthest land in the block (history from the
        // sky beside a ridge, while moving) would make deferred1 take it for cloud behind the land and lay none there.
        float depth = 0.0;
        ivec2 last = ivec2(cloudScreenSize()) - 1;
        for (int y = 0; y < CLOUD_STEP; y++) {
            for (int x = 0; x < CLOUD_STEP; x++) {
                depth = max(depth, texelFetch(depthtex0, min(texel * CLOUD_STEP + ivec2(x, y), last), 0).r);
            }
        }
        // Not where the march went on past the land and found its cloud beyond it, or none: those lie behind it.
        if (depth < 1.0 && cloudHasDistance(resultD)) {
            vec4 land = gbufferProjectionInverse * vec4(vec3(cloudLowUv(texel), depth) * 2.0 - 1.0, 1.0);
            float landD = length(land.xyz / land.w);
            if (!(cloudMarchPastLand(texel, depth, 0.005) && (!cloudHasDistance(currentD) || currentD > landD))) {
                resultD = min(resultD, landD);
            }
        }
        // Cloud with no distance would pass for none over every pixel, near land too: none is kept.
        if (!cloudHasDistance(resultD)) {
            result = vec4(0.0);
            resultD = 1e6;
        }
    }
    if (even) {
        imageStore(cloud_hist0_img, texel, result);
        imageStore(cloud_histd0_img, texel, vec4(resultD));
    } else {
        imageStore(cloud_hist1_img, texel, result);
        imageStore(cloud_histd1_img, texel, vec4(resultD));
    }
}
#else
void main() {}
#endif
