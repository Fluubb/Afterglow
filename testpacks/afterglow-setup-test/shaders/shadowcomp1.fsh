#version 120
// Keeps only blue in the top half of what shadowcomp wrote: see shaders.properties.
uniform sampler2D shadowcolor0;
varying vec2 texcoord;

/* DRAWBUFFERS:0 */
void main() {
    vec4 color = texture2D(shadowcolor0, texcoord);
    gl_FragData[0] = texcoord.y > 0.5 ? vec4(0.0, 0.0, 1.0, 1.0) * color : color;
}
