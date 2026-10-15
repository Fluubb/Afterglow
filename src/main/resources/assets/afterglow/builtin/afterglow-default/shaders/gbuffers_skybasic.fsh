#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/sky.glsl"
varying vec3 viewPos;
varying vec4 tint;

/* DRAWBUFFERS:0 */
void main() {
    // Stars are drawn by this program too, as small bright quads with an alpha above zero and a grey tint.
    bool star = tint.r == tint.g && tint.g == tint.b && tint.a > 0.0 && tint.r > 0.25;
    vec3 sky = skyColor(normalize(viewPos)) * agSkyStrength;
    gl_FragData[0] = vec4(star ? tint.rgb * (1.0 - dayAmount()) : sky, 1.0);
}
