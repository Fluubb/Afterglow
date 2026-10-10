#version 120

uniform sampler2D colortex0;
uniform sampler2D depthtex0;
uniform float near;
uniform float far;

varying vec2 texcoord;

/* DRAWBUFFERS:01 */
/*
const int colortex1Format = RGBA16F;
*/

void main() {
    float depth = texture2D(depthtex0, texcoord).r;
    float ndc = depth * 2.0 - 1.0;
    float dist = (2.0 * near * far) / (far + near - ndc * (far - near));
    gl_FragData[0] = texture2D(colortex0, texcoord);
    gl_FragData[1] = vec4(vec3(dist / 64.0), 1.0);
}
