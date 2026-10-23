#version 120
varying vec2 texcoord;
varying vec4 tint;
varying vec3 viewPos;
// Where on the game's celestial quad, which it builds from -1 to 1 across x and z.
varying vec2 quadPos;
void main() {
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    viewPos = view.xyz;
    gl_Position = gl_ProjectionMatrix * view;
    texcoord = gl_MultiTexCoord0.xy;
    tint = gl_Color;
    quadPos = gl_Vertex.xz;
}
