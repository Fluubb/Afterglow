#version 120
attribute vec4 mc_Entity;
attribute vec4 at_tangent;
attribute vec4 mc_midTexCoord;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 normal;
varying vec4 tangent;
varying vec2 midcoord;
varying float blockId;

void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
    normal = gl_Normal;
    tangent = at_tangent;
    midcoord = mc_midTexCoord.xy;
    blockId = mc_Entity.x;
}
