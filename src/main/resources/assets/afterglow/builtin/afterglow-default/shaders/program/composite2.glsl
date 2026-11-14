#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/sky.glsl"
#if CLOUDS >= 2
#include "/lib/clouds.glsl"
#endif
#include "/lib/view.glsl"
uniform sampler2D colortex0;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
varying vec2 texcoord;

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#if CLOUDS >= 2 && !defined NETHER && !defined END
    // Water and glass are drawn after deferred1 laid the clouds over the land: where they lie farther than the cloud
    // layer (an ocean seen from above the clouds), the clouds go over them here.
    if (isEyeInWater == 0) {
        float depth0 = texture2D(depthtex0, texcoord).r;
        float depth1 = texture2D(depthtex1, texcoord).r;
        if (depth0 < depth1) {
            vec3 translucentPos = viewPosition(texcoord, depth0);
            vec4 clouds = cloudsTo(normalize(translucentPos), length(translucentPos));
            color = color * (1.0 - clouds.a) + clouds.rgb;
        }
    }
#endif
    gl_FragData[0] = vec4(color, 1.0);
}
