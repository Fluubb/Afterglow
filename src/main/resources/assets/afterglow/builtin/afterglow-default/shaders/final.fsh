#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
uniform sampler2D colortex0;
#ifdef AFTERGLOW_PASS_EXPOSURE
// One texel, written by Afterglow's exposure pass: r the exposure, g the log2 brightness the eye has adapted to.
uniform sampler2D exposure_sampler;
#endif
#ifdef AFTERGLOW_PASS_BLOOM
// Written by Afterglow's bloom pass.
uniform sampler2D bloom_sampler;
#endif
varying vec2 texcoord;

#include "/lib/finish.glsl"

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef AFTERGLOW_PASS_BLOOM
    color += texture2D(bloom_sampler, texcoord).rgb * 0.12 * agBloomStrength;
#endif
    float exposure = 1.0;
    // The log2 brightness the eye has adapted to; without auto exposure, as bright as a lit day.
    float adapted = -1.0;
#ifdef AFTERGLOW_PASS_EXPOSURE
    vec2 meter = texture2D(exposure_sampler, vec2(0.5)).rg;
    exposure = meter.r > 0.0 ? meter.r : 1.0;
    adapted = meter.r > 0.0 ? meter.g : adapted;
#endif
    color = finishColor(color, exposure, adapted, texcoord);
    // To the screen as a plain 2.2 power, as monitors show it: the sRGB curve's straight foot crushes the deepest shade.
    color = pow(clamp(color, 0.0, 1.0), vec3(1.0 / 2.2));
    // Dither against banding: interleaved gradient noise, which leaves no clumps a hash would.
    float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    color += (noise - 0.5) / 255.0;
    gl_FragColor = vec4(color, 1.0);
}
