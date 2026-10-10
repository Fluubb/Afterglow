#version 120
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (texcoord.x > 0.667) {
        color = texture2D(colortex2, texcoord).rgb;
    } else if (texcoord.x > 0.333) {
        color = texture2D(colortex1, texcoord).rgb;
    }
    gl_FragColor = vec4(color, 1.0);
}
