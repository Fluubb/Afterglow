#version 120
// What the light keeps of its colour when it passes through this fragment: the block's own colour.
uniform sampler2D tex;
varying vec2 texcoord;
varying vec4 tint;

const int shadowMapResolution = 2048;
const float shadowDistance = 96.0;
const float sunPathRotation = -30.0;
const bool shadowHardwareFiltering = true;

/* DRAWBUFFERS:0 */
void main() {
    vec4 albedo = texture2D(tex, texcoord) * tint;
    gl_FragData[0] = vec4(albedo.rgb, 1.0);
}
