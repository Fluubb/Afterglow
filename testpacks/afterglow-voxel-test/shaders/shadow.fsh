#version 120
uniform sampler2D tex;
uniform sampler2D textureAtlas;
varying vec2 texcoord;
varying vec4 tint;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(std430, binding = 0) buffer counter {
    uint faces;
    uint atlasInShadow;
    uint atlasInCompute;
} faceCount;
#endif

const int shadowMapResolution = 1024;
const float shadowDistance = 64.0;

/* DRAWBUFFERS:0 */
void main() {
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    // Not black where terrain is drawn, once the custom texture is bound in the shadow program.
    atomicMax(faceCount.atlasInShadow, uint(dot(texture2D(textureAtlas, texcoord).rgb, vec3(85.0))));
#endif
    gl_FragData[0] = texture2D(tex, texcoord) * tint;
}
