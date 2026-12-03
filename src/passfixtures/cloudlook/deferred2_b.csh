#version 430 compatibility
// For the tests only (CloudMarchDeviceTest's pack-look pictures): finishes cloud_look_img, which deferred2_a left in
// linear light, as final does (lib/finish.glsl: exposure, white balance, contrast, the tone curve, grading, vignette;
// then the display's 2.2 power), with the exposure the test metered with Afterglow's exposure pass over it in
// cloud_look_exposure_img (r the exposure, g the adapted log2 brightness). No bloom and no dither.
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/finish.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;

layout (rgba16f) uniform image2D cloud_look_img;
layout (rgba16f) uniform image2D cloud_look_exposure_img;

void main() {
    ivec2 pixel = ivec2(gl_GlobalInvocationID.xy);
    ivec2 size = imageSize(cloud_look_img);
    if (any(greaterThanEqual(pixel, size))) {
        return;
    }
    vec2 texcoord = (vec2(pixel) + 0.5) / vec2(size);
    vec2 meter = imageLoad(cloud_look_exposure_img, ivec2(0)).rg;
    float exposure = meter.r > 0.0 ? meter.r : 1.0;
    float adapted = meter.r > 0.0 ? meter.g : -1.0;
    vec3 color = finishColor(imageLoad(cloud_look_img, pixel).rgb, exposure, adapted, texcoord);
    imageStore(cloud_look_img, pixel, vec4(pow(clamp(color, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0));
}
