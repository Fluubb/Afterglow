#version 120

#include "lib/common.glsl"

uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform float frameTimeCounter;

varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (texcoord.x < 0.333) {
        color = texture2D(colortex1, texcoord).rgb;
    } else if (texcoord.x > 0.666) {
        float pulse = 0.5 + 0.5 * sin(frameTimeCounter * 2.0);
        color = mix(color, vec3(luma(color)), pulse);
    }
    gl_FragColor = vec4(color, 1.0);
}
