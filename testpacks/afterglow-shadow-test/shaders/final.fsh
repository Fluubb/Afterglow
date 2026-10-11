#version 120
// The frame, with the shadow map's depth in the bottom-left corner.
uniform sampler2D colortex0;
uniform sampler2D shadowtex0;
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (texcoord.x < 0.25 && texcoord.y < 0.25) {
        color = vec3(texture2D(shadowtex0, texcoord * 4.0).r);
    }
    gl_FragColor = vec4(color, 1.0);
}
