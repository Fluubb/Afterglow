#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
uniform sampler2D colortex0;
#ifdef AUTO_EXPOSURE
const bool colortex0MipmapEnabled = true;
#endif
#ifdef BLOOM
uniform sampler2D colortex3;
#endif
varying vec2 texcoord;

vec3 acesFit(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef BLOOM
    color += texture2D(colortex3, texcoord).rgb * 0.12;
#endif
    float exposure = 1.0;
#ifdef AUTO_EXPOSURE
    float average = dot(texture2DLod(colortex0, vec2(0.5), 12.0).rgb, vec3(0.2126, 0.7152, 0.0722));
    exposure = clamp(0.18 / max(average, 0.0001), 0.5, 2.5);
#endif
    color = acesFit(color * exposure * exp2(agExposureBias));
    // Grading: lift, gamma, gain.
    color = pow(max(color * agGrade.z + agGrade.x * (1.0 - color), 0.0), vec3(1.0 / agGrade.y));
    float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
    color = mix(vec3(luma), color, agSaturation);
    vec2 centred = texcoord - 0.5;
    color *= 1.0 - agVignette * dot(centred, centred) * 1.6;
    color = pow(color, vec3(1.0 / 2.2));
    // Dither against banding.
    float noise = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453);
    color += (noise - 0.5) / 255.0;
    gl_FragColor = vec4(color, 1.0);
}
