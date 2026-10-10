#version 120
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D colortex3;
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex1, texcoord).rgb;
    if (texcoord.x > 0.75) {
        color = texture2D(colortex3, texcoord).rgb;
    } else if (texcoord.x > 0.5) {
        color = texture2D(colortex2, texcoord).rgb;
    } else if (texcoord.x > 0.25) {
        color = texture2D(colortex0, texcoord).rgb;
    }
    gl_FragColor = vec4(color, 1.0);
}
