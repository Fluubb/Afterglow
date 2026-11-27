#version 430 compatibility
// Marches Cumulus clouds at low resolution (lib/clouds/temporal.glsl), just before deferred1: one pixel of each block
// of the screen a frame, a different one each frame. The march reaches as far as the farthest thing the block shows,
// so a texel at a hill's edge holds the clouds behind the hill; deferred1 leaves them off the hill by their distance.
// Runs only where Cumulus has its noise volume (see shaders.properties).
// Copied line for line into Afterglow's native cloudmarch pass (march in src/main/passes/cloudmarch/cloudmarch.slang).
#define CLOUD_MARCHER
// The values lib/clouds/cumulus.glsl marks precise, as the native pass's copy does.
#define CUMULUS_PRECISE precise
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

// The pixel this texel marches this frame, for the march's dither.
ivec2 cloudPixel;
#define CLOUD_PIXEL cloudPixel
#include "/lib/clouds.glsl"
#include "/lib/clouds/temporal.glsl"
#include "/lib/clouds/mountain.glsl"

uniform sampler2D depthtex0;
layout (rgba16f) uniform image2D cloud_raw_img;
layout (r32f) uniform image2D cloud_rawd_img;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

void main() {
    ivec2 texel = ivec2(gl_GlobalInvocationID.xy);
    if (any(greaterThanEqual(texel, imageSize(cloud_raw_img)))) {
        return;
    }
    cloudPixel = cloudJitterPixel(texel);
    // The farthest thing in the block.
    ivec2 last = ivec2(cloudScreenSize()) - 1;
    float depth = 0.0;
    // And the nearest, for the low mountain cloud (below).
    float nearDepth = 1.0;
    for (int y = 0; y < CLOUD_STEP; y++) {
        for (int x = 0; x < CLOUD_STEP; x++) {
            float z = texelFetch(depthtex0, min(texel * CLOUD_STEP + ivec2(x, y), last), 0).r;
            depth = max(depth, z);
            nearDepth = min(nearDepth, z);
        }
    }
    vec2 uv = (vec2(cloudPixel) + cloudJitterOffset()) / cloudScreenSize();
    vec3 viewDir = normalize(viewPosition(uv, 1.0));
    float sceneDistance = depth >= 1.0 ? 1e9 : length(viewPosition(uv, depth));
    // Land whose share deferred2 shows the clouds behind (far, or deep in haze, with every cloud beyond it): marched
    // on past it, so the history holds those clouds at their own distances, beyond the land.
    bool pastLand = depth < 1.0 && cloudMarchPastLand(texel, depth, 0.01);

    vec4 clouds = cloudsTo(viewDir, pastLand ? 1e9 : sceneDistance);
    float d = clouds.a > 0.0 ? cloudMarchDistance : 1e6;
    // Land covering the whole block nearer than where the ray meets the cloud layer: the march saw nothing of the
    // clouds here, which deferred1_b must not take for clear sky.
    vec3 dir = mat3(gbufferModelViewInverse) * viewDir;
    vec2 span = layerSpan(cameraPosition.y, dir.y, cloudAltitude(), cumulusLayerTop());
    if (span.x >= 0.0 && sceneDistance < span.x && !pastLand) {
        d = -1.0;
    }
#ifdef CLOUD_GROUND
    // The low cloud on the mountain slopes, in front of the land: laid with the clouds front to back by their
    // distances, the distance kept weighted by how much of each shows. Over land below the cloud layer it is all there
    // is, and the block is no longer covered. It hangs right against the slopes, so it is marched only to the nearest
    // land in the block: to the farthest, its distance would lie past the block's nearer pixels and deferred1 would
    // leave it off them, in a patchwork.
    float bandD;
    bool bandMarched;
    float nearDistance = nearDepth >= 1.0 ? 1e9 : length(viewPosition(uv, nearDepth));
    vec4 band = marchMountainClouds(viewDir, dir, nearDistance, bandD, bandMarched);
    // The band in front of land the march went past: it alone is kept, as over land not marched past.
    if (pastLand && band.a > 0.0) {
        d = -1.0;
    }
    if (band.a <= 0.0 && bandMarched && d < 0.0) {
        // Read for the band and none found this frame: clear here, not covered, so the history keeps building the
        // band up from the frames that find it instead of hiding the texel.
        d = 1e6;
    } else if (band.a > 0.0) {
        if (d < 0.0 || clouds.a <= 0.0) {
            clouds = band;
            d = bandD;
        } else {
            float weight = band.a + clouds.a;
            d = (band.a * bandD + clouds.a * d) / weight;
            clouds = bandD < cloudMarchDistance ? band + clouds * (1.0 - band.a) : clouds + band * (1.0 - clouds.a);
        }
    }
#endif
    imageStore(cloud_raw_img, texel, clouds);
    imageStore(cloud_rawd_img, texel, vec4(d));
}
#else
void main() {}
#endif
