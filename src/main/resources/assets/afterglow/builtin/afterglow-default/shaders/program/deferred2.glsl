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
#ifdef HORIZON
#include "/lib/fog.glsl"
#endif
varying vec2 texcoord;

#if CLOUDS >= 2
// The clouds that lie behind land d blocks away in direction viewDir (view space; worldRay the same in world space),
// seen through the air that hides it. deferred1 faded land at the edge of the loaded world into the bare sky, or the
// far surface below its edge (worldEdgeColor), and hazed far land toward the haze's colour, so far hills stood as
// cut-outs of sky or grey against the clouds beside them. Here the clouds behind are laid over that sky as far as the edge fade goes, so the last
// land melts into sky and cloud alike; and the haze in front of land with clouds behind leans toward them, more the
// thicker it is (backdropHazeLean). Only where the eye is below the clouds and every cloud along the ray lies beyond
// the land. Cumulus from the history has the clouds behind land where its march went on past it
// (cloudMarchPastLand, lib/clouds/temporal.glsl: the same test at the middle of each block).
vec3 cloudsBehindLand(vec3 color, vec3 viewDir, vec3 worldRay, float d) {
    float base = shellHits(cameraPosition.y, worldRay.y / d, cloudAltitude()).x;
    if (base < d) {
        return color;
    }
    float edge = worldEdgeFade(worldRay);
    float lean = backdropHazeLean(viewDir * d, worldRay, d, edge);
    if (edge + lean < 0.01) {
        return color;
    }
#ifdef CLOUDS_FROM_HISTORY
    vec4 behind = cloudsUpsampledBehind(texcoord, d);
#else
    vec4 behind = cloudsTo(viewDir, 1e9);
#endif
    if (behind.a <= 0.0) {
        return color;
    }
    float open = fogOpen(texture2D(colortex1, texcoord).a);
    color += edge * (behind.rgb - behind.a * worldEdgeColor(viewDir, worldRay / d, open));
    return color + lean * (behind.rgb - behind.a * hazeColorTo(viewDir, open));
}
#endif

// colortex5 keeps the picture as it is before the water is drawn: composite reads it for what shows through the
// water, bent by refraction from above and by the surface's window from below.
/* DRAWBUFFERS:05 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef HORIZON
    // The far surface (lib/horizon.glsl), on the sky below its edge and under the clouds: it hides the sun, the moon
    // and the stars as land does. Not from under water, where the sky is seen through the water's surface.
    if (isEyeInWater == 0 && texture2D(depthtex0, texcoord).r >= 1.0) {
        vec3 skyDir = normalize((gbufferProjectionInverse * vec4(texcoord * 2.0 - 1.0, 1.0, 1.0)).xyz);
        vec3 skyWorldDir = mat3(gbufferModelViewInverse) * skyDir;
        float cover = horizonCover(skyWorldDir);
        if (cover > 0.0) {
            color = mix(color, horizonColor(skyDir, skyWorldDir, hazeColorTo(skyDir)), cover);
        }
    }
#endif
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
            if (cameraPosition.y < cloudAltitude()) {
                color = cloudsBehindLand(color, viewDir, worldDir * sceneDist, sceneDist);
            }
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
