#version 120
varying vec3 viewPos;
varying vec4 tint;

void main() {
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    viewPos = view.xyz;
    tint = gl_Color;
    gl_Position = gl_ProjectionMatrix * view;
}
