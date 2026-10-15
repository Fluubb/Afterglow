#version 120
varying vec4 tint;
varying vec3 viewPos;

void main() {
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    viewPos = view.xyz;
    gl_Position = gl_ProjectionMatrix * view;
    tint = gl_Color;
}
