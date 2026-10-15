#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
#ifdef SHADOWS
uniform sampler2D shadowtex0;
#endif
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"
varying vec2 texcoord;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

#ifdef WATER_REFRACTION
/* DRAWBUFFERS:05 */
#else
/* DRAWBUFFERS:0 */
#endif
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    vec4 material = texture2D(colortex2, texcoord);
    float depth = texture2D(depthtex0, texcoord).r;
    if (material.a > 0.5 && depth < 1.0) {
        vec4 data = texture2D(colortex1, texcoord);
        vec3 viewPos = viewPosition(texcoord, depth);
        color = shade(color, viewPos, decodeNormal(data.rg), data.ba, material.b, material.g);
        color = applyFog(color, viewPos);
    }
    gl_FragData[0] = vec4(color, 1.0);
#ifdef WATER_REFRACTION
    gl_FragData[1] = vec4(color, 1.0);
#endif
}
