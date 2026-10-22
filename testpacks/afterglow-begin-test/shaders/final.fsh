#version 430 compatibility
// The frame, with the begin program's frame count as a cycling colour in the bottom-left corner (see shaders.properties).
uniform sampler2D colortex0;
uniform float viewHeight;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D count_sampler;
#endif
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (gl_FragCoord.x < 0.2 * viewHeight && gl_FragCoord.y < 0.2 * viewHeight) {
        color = vec3(0.4);
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
        uint frames = texelFetch(count_sampler, ivec3(0), 0).r;
        if (frames > 0u) {
            float t = float(frames % 60u) / 60.0 * 6.2832;
            color = 0.5 + 0.5 * cos(t + vec3(0.0, 2.1, 4.2));
        }
#endif
    }
    gl_FragColor = vec4(color, 1.0);
}
