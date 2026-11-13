#version 120
// What begin wrote, with a ramp of green up the screen added: see shaders.properties.
uniform sampler2D colortex5;
varying vec2 texcoord;

/* DRAWBUFFERS:4 */
void main() {
    gl_FragData[0] = vec4(texture2D(colortex5, texcoord).r, texcoord.y, 0.0, 1.0);
}
