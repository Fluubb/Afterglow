#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/fog.glsl"
varying vec4 tint;
varying vec3 viewPos;

/* DRAWBUFFERS:0 */
void main() {
    gl_FragData[0] = vec4(applyFog(pow(tint.rgb, vec3(2.2)), viewPos), tint.a);
}
