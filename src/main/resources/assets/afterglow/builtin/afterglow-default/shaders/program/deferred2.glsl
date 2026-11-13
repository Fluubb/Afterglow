#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/view.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
#if CLOUDS >= 2
#include "/lib/clouds.glsl"
#endif
varying vec2 texcoord;

// colortex5 keeps the picture as it is before the water is drawn: composite reads it for what shows through the
// water, bent by refraction from above and by the surface's window from below.
/* DRAWBUFFERS:05 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#if CLOUDS >= 2
    float depth = texture2D(depthtex0, texcoord).r;
    if (depth >= 1.0) {
        vec3 farView = (gbufferProjectionInverse * vec4(texcoord * 2.0 - 1.0, 1.0, 1.0)).xyz;
#ifdef CLOUDS_FROM_HISTORY
        vec4 clouds = cloudsUpsampled(texcoord, 1e9);
#else
        vec4 clouds = cloudsTo(normalize(farView));
#endif
        color = color * (1.0 - clouds.a) + clouds.rgb;
    } else if (texture2D(colortex2, texcoord).a > 0.5) {
        vec3 farView = (gbufferProjectionInverse * vec4(texcoord * 2.0 - 1.0, 1.0, 1.0)).xyz;
        vec3 viewDir = normalize(farView);
        vec3 worldDir = mat3(gbufferModelViewInverse) * viewDir;
        if (cameraPosition.y >= cloudAltitude() || worldDir.y > 0.0) {
            float sceneDist = linearDepth(depth) * (length(farView) / -farView.z);
#ifdef CLOUDS_FROM_HISTORY
            vec4 clouds = cloudsUpsampled(texcoord, sceneDist);
#else
            vec4 clouds = cloudsTo(viewDir, sceneDist);
#endif
            color = color * (1.0 - clouds.a) + clouds.rgb;
        }
    }
#endif
    gl_FragData[0] = vec4(color, 1.0);
    gl_FragData[1] = vec4(color, 1.0);
}
