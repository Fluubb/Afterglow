#version 430 compatibility
// The frame, with three squares along the bottom-left: see shaders.properties.
uniform sampler2D colortex0;
uniform sampler2D colortex4;
uniform sampler2D shadowcolor0;
uniform float viewHeight;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D state_sampler;
#endif
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    float side = 0.3 * viewHeight;
    vec2 pixel = gl_FragCoord.xy;
    int square = int(floor(pixel.x / side));
    vec2 inSquare = vec2(pixel.x - float(square) * side, pixel.y) / side;
    if (pixel.y < side && square == 0) {
        color = vec3(0.4);
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
        uint runs = texelFetch(state_sampler, ivec3(0), 0).r;
        color = runs == 1u ? vec3(0.0, 1.0, 0.0) : (runs == 0u ? vec3(1.0, 0.0, 0.0) : vec3(1.0, 1.0, 0.0));
#endif
    } else if (pixel.y < side && square == 1) {
        color = texture2D(colortex4, vec2(0.5)).rgb;
    } else if (pixel.y < side && square == 2) {
        color = texture2D(shadowcolor0, inSquare).rgb;
    }
    gl_FragColor = vec4(color, 1.0);
}
