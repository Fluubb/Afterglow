#version 120
// Opaque terrain as the game draws it, and vertical stripes in colortex4 for the water program to read.
uniform sampler2D texture;
varying vec2 texcoord;
varying vec4 tint;

/* DRAWBUFFERS:04 */
void main() {
    gl_FragData[0] = texture2D(texture, texcoord) * tint;
    gl_FragData[1] = vec4(vec3(step(0.5, fract(gl_FragCoord.x / 96.0))), 1.0);
}
