#version 120
#include "/lib/settings.glsl"
uniform sampler2D colortex0;
const bool colortex0MipmapEnabled = true;
varying vec2 texcoord;

/* DRAWBUFFERS:3 */
void main() {
    vec3 bloom = vec3(0.0);
    float weight = 0.0;
    for (int i = 0; i < BLOOM_LEVELS; i++) {
        float w = 1.0 / float(i + 1);
        bloom += texture2DLod(colortex0, texcoord, float(i + 2)).rgb * w;
        weight += w;
    }
    bloom /= weight;
    float luma = dot(bloom, vec3(0.2126, 0.7152, 0.0722));
    bloom *= smoothstep(0.6, 2.0, luma);
    gl_FragData[0] = vec4(bloom, 1.0);
}
