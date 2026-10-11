#version 120
// The frame, with a magenta cast where the water program marked colortex5 this frame.
uniform sampler2D colortex0;
uniform sampler2D colortex5;
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (texture2D(colortex5, texcoord).r > 0.5) {
        color = mix(color, vec3(1.0, 0.0, 1.0), 0.3);
    }
    gl_FragColor = vec4(color, 1.0);
}
