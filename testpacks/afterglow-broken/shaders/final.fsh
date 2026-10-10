#version 120

#include "lib/broken.glsl"

uniform sampler2D colortex0;
varying vec2 texcoord;

void main() {
    gl_FragColor = vec4(tint(texture2D(colortex0, texcoord).rgb), 1.0);
}
