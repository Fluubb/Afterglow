#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
uniform sampler2D colortex0;
#ifdef AUTO_EXPOSURE
// Written by composite3 into a block in its corner.
uniform sampler2D colortex4;
#endif
#ifdef BLOOM
uniform sampler2D colortex3;
#endif
varying vec2 texcoord;

vec3 acesFit(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

// AgX, as fitted by Benjamin Wrensch: hues stay put and bright colours turn white instead of more saturated.
vec3 agx(vec3 x) {
    const mat3 inset = mat3(0.842479, 0.042328, 0.042376, 0.078434, 0.878469, 0.078434, 0.079224, 0.079166, 0.879143);
    const mat3 outset = mat3(1.196879, -0.052897, -0.052972, -0.098021, 1.151903, -0.098043, -0.099030, -0.098961, 1.151074);
    const float minEv = -12.47393;
    const float maxEv = 4.026069;
    x = clamp(log2(max(inset * x, 1e-10)), minEv, maxEv);
    x = (x - minEv) / (maxEv - minEv);
    vec3 x2 = x * x;
    vec3 x4 = x2 * x2;
    x = 15.5 * x4 * x2 - 40.14 * x4 * x + 31.96 * x4 - 6.868 * x2 * x + 0.4298 * x2 + 0.1191 * x - 0.00232;
    // Back to linear light: grading and the sRGB step below expect it.
    return pow(clamp(outset * x, 0.0, 1.0), vec3(2.2));
}

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef BLOOM
    color += texture2D(colortex3, texcoord).rgb * 0.12 * agBloomStrength;
#endif
    float exposure = 1.0;
#ifdef AUTO_EXPOSURE
    exposure = texture2D(colortex4, vec2(0.008)).r;
    exposure = exposure > 0.0 ? exposure : 1.0;
#endif
    color *= exposure * exp2(agExposureBias);
    // A little contrast around mid grey before the curve, in proportion: shade goes deeper, light a little brighter,
    // and colours keep their ratios.
    color = 0.18 * pow(max(color, 0.0) / 0.18, vec3(1.08));
    color = agTonemap > 0.5 ? agx(color * 1.4) : acesFit(color);
    // Both curves wash bright colours toward white: give saturation back, most of it to the bright parts.
    float toned = dot(color, vec3(0.2126, 0.7152, 0.0722));
    color = clamp(mix(vec3(toned), color, 1.06 + 0.2 * smoothstep(0.35, 0.9, toned)), 0.0, 1.0);
    // Grading: lift, gamma, gain.
    color = pow(max(color * agGrade.z + agGrade.x * (1.0 - color), 0.0), vec3(1.0 / agGrade.y));
    float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
    color = mix(vec3(luma), color, agSaturation);
    vec2 centred = texcoord - 0.5;
    color *= 1.0 - agVignette * dot(centred, centred) * 1.6;
    color = pow(color, vec3(1.0 / 2.2));
    // Dither against banding: interleaved gradient noise, which leaves no clumps a hash would.
    float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    color += (noise - 0.5) / 255.0;
    gl_FragColor = vec4(color, 1.0);
}
