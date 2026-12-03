#version 430 compatibility
// For the tests only (CloudMarchDeviceTest's pack-look pictures): the clouds over the pack's own sky, for every pixel
// of a frame of sky, as the game puts them together: the sky as gbuffers_skybasic draws it (sky colour, sun disc,
// stars, high cloud), the far surface and the clouds as deferred2's sky branch lays them over it. Written to
// cloud_look_img in linear light, before exposure, with the clouds' cover in alpha. Left out: the composites between
// deferred2 and final (volumetric light and the rest) and bloom.
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/view.glsl"
#include "/lib/sky.glsl"
#if CLOUDS != 0
#include "/lib/weather/high.glsl"
#endif
#if CLOUDS >= 2
#include "/lib/clouds.glsl"
#endif
#ifdef HORIZON
#include "/lib/fog.glsl"
#endif

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;

layout (rgba16f) uniform image2D cloud_look_img;

void main() {
    ivec2 pixel = ivec2(gl_GlobalInvocationID.xy);
    ivec2 size = imageSize(cloud_look_img);
    if (any(greaterThanEqual(pixel, size))) {
        return;
    }
    vec2 texcoord = (vec2(pixel) + 0.5) / vec2(size);
    vec3 farView = (gbufferProjectionInverse * vec4(texcoord * 2.0 - 1.0, 1.0, 1.0)).xyz;
    vec3 dir = normalize(farView);
    // gbuffers_skybasic, Overworld.
    vec3 color = skyColor(dir) * agSkyStrength;
    color += sunDiscColor() * sunShape(dir);
    if (dot(dir, normalize(upPosition)) > -0.05) {
        color += starField(dir);
    }
#if CLOUDS != 0
    vec4 high = highCloud(dir);
    color = color * (1.0 - high.a) + high.rgb;
#endif
    // deferred2, where depthtex0 is 1 (no land in these frames).
#ifdef HORIZON
    vec3 skyWorldDir = mat3(gbufferModelViewInverse) * dir;
    float cover = horizonCover(skyWorldDir);
    if (cover > 0.0) {
        color = mix(color, horizonColor(dir, skyWorldDir, hazeColorTo(dir)), cover);
    }
#endif
    vec4 clouds = vec4(0.0);
#if CLOUDS >= 2
#ifdef CLOUDS_FROM_HISTORY
    clouds = cloudsUpsampled(texcoord, 1e9);
#else
    clouds = cloudsTo(dir);
#endif
    color = color * (1.0 - clouds.a) + clouds.rgb;
#endif
    imageStore(cloud_look_img, pixel, vec4(color, clouds.a));
}
