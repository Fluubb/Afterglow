#version 120

uniform sampler2D colortex0;
uniform float viewWidth;

varying vec2 texcoord;

/* DRAWBUFFERS:0 */

void main() {
    vec4 sum = vec4(0.0);
    for (int i = -4; i <= 4; i++) {
        sum += texture2D(colortex0, texcoord + vec2(float(i) * 2.0 / viewWidth, 0.0));
    }
    gl_FragData[0] = sum / 9.0;
}
