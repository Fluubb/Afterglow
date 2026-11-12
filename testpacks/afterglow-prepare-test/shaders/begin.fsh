#version 120
// A ramp of red across the screen: see shaders.properties.
varying vec2 texcoord;

/* DRAWBUFFERS:5 */
void main() {
    gl_FragData[0] = vec4(texcoord.x, 0.0, 0.0, 1.0);
}
