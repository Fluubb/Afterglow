#version 120

uniform sampler2D colortex0;
uniform float viewHeight;

varying vec2 texcoord;

/* DRAWBUFFERS:0 */

void main() {
    vec4 sum = vec4(0.0);
    for (int i = -4; i <= 4; i++) {
        sum += texture2D(colortex0, texcoord + vec2(0.0, float(i) * 2.0 / viewHeight));
    }
    gl_FragData[0] = sum / 9.0;
}
