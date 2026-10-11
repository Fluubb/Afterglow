#version 120
// Runs after opaque geometry and before translucent geometry: solid blocks turn red, water and glass do not.
uniform sampler2D colortex0;
varying vec2 texcoord;

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    gl_FragData[0] = vec4(color * vec3(1.0, 0.45, 0.45), 1.0);
}
