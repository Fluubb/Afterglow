#version 120
uniform mat4 gbufferModelViewInverse;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 shadowPos;

void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
    // Camera-relative world position, then into the shadow map: xy is where to look, z what to compare.
    vec4 world = gbufferModelViewInverse * (gl_ModelViewMatrix * gl_Vertex);
    vec4 clip = shadowProjection * (shadowModelView * world);
    shadowPos = clip.xyz * 0.5 + 0.5;
}
