#version 430 compatibility
// What the prepare pass's compute programs left, as a colour: see shaders.properties.
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D state_sampler;
#endif
varying vec2 texcoord;

/* DRAWBUFFERS:4 */
void main() {
    vec3 color = vec3(0.4);
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    uint order = texelFetch(state_sampler, ivec3(1, 0, 0), 0).r;
    color = order == 3u ? vec3(0.0, 1.0, 0.0) : (order == 0u ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 0.0, 1.0));
#endif
    gl_FragData[0] = vec4(color, 1.0);
}
