#version 120
uniform sampler2D tex;
varying vec2 texcoord;
varying vec4 tint;

const int shadowMapResolution = 1024;
const float shadowDistance = 64.0;

/* DRAWBUFFERS:0 */
void main() {
    gl_FragData[0] = texture2D(tex, texcoord) * tint;
}
