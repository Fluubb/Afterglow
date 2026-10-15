#version 120
#include "/lib/settings.glsl"
#include "/lib/distort.glsl"
attribute vec4 mc_Entity;
varying vec2 texcoord;
varying vec4 tint;
varying float isWater;

void main() {
    gl_Position = ftransform();
    gl_Position.xy = distortShadow(gl_Position.xy);
    gl_Position.z *= SHADOW_Z_SCALE;
    texcoord = gl_MultiTexCoord0.xy;
    tint = gl_Color;
    isWater = mc_Entity.x - 10000.0 == float(MAT_WATER) ? 1.0 : 0.0;
}
