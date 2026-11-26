#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/view.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
#if CLOUDS >= 2
#include "/lib/clouds.glsl"
#endif
varying vec2 texcoord;

#if CLOUDS >= 2 && !defined CLOUDS_FROM_HISTORY
// How far the haze over land leans toward the clouds behind it: 0 not at all, 1 by the haze's own share again.
const float CLOUD_BACKDROP_HAZE = 1.0;

// The clouds that lie behind land d blocks away in direction viewDir (view space; worldRay the same in world space),
// seen through the air that hides it. deferred1 faded land at the edge of the loaded world into the bare sky
// (worldEdgeColor) and hazed far land toward the haze's colour, so far hills stood as cut-outs of sky or grey against
// the clouds beside them. Here the clouds behind are laid over that sky as far as the edge fade goes, so the last
// land melts into sky and cloud alike; and the haze in front of land with clouds behind leans toward them, more the
// thicker it is (its share squared, so near land keeps its outline and the shapes behind never show through it).
// Only where the eye is below the clouds and every cloud along the ray lies beyond the land. Cumulus read from the
// history has no clouds behind land (its march stops at the scene): there the edge keeps the bare sky.
vec3 cloudsBehindLand(vec3 color, vec3 viewDir, vec3 worldRay, float d) {
    float base = shellHits(cameraPosition.y, worldRay.y / d, cloudAltitude()).x;
    if (base < d) {
        return color;
    }
    float edge = worldEdgeFade(worldRay);
    float haze = clamp(hazeAmountWorld(viewDir * d, worldRay, d), 0.0, 1.0);
    float lean = (1.0 - edge) * haze * haze * CLOUD_BACKDROP_HAZE;
    if (edge + lean < 0.01) {
        return color;
    }
    vec4 behind = cloudsTo(viewDir, 1e9);
    if (behind.a <= 0.0) {
        return color;
    }
    float open = fogOpen(texture2D(colortex1, texcoord).a);
    color += edge * (behind.rgb - behind.a * worldEdgeColor(viewDir, open));
    return color + lean * (behind.rgb - behind.a * hazeColorTo(viewDir, open));
}
#endif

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
#ifndef CLOUDS_FROM_HISTORY
            if (cameraPosition.y < cloudAltitude()) {
                color = cloudsBehindLand(color, viewDir, worldDir * sceneDist, sceneDist);
            }
#endif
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
