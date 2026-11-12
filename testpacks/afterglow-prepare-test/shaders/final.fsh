#version 120
// The frame, with what prepare wrote in a square in the bottom-left corner: see shaders.properties.
uniform sampler2D colortex0;
uniform sampler2D colortex4;
uniform float viewHeight;
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    float side = 0.2 * viewHeight;
    if (gl_FragCoord.x < side && gl_FragCoord.y < side) {
        color = texture2D(colortex4, gl_FragCoord.xy / side).rgb;
    }
    gl_FragColor = vec4(color, 1.0);
}
