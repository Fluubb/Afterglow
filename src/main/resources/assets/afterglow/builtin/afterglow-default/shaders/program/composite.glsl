#define SIMPLE_SHADOW
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/sky.glsl"
#include "/lib/water.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
// The picture before the water was drawn (deferred1).
uniform sampler2D colortex5;
#include "/lib/lighting.glsl"
#include "/lib/view.glsl"
#include "/lib/caustics.glsl"
varying vec2 texcoord;

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (isEyeInWater == 1) {
        gl_FragData[0] = vec4(color, 1.0);
        return;
    }
    float depth0 = texture2D(depthtex0, texcoord).r;
    float depth1 = texture2D(depthtex1, texcoord).r;
    float material = floor(texture2D(colortex2, texcoord).r * 255.0 + 0.5);
    bool water = material == float(MAT_WATER) && depth0 < depth1 + 0.00001;
    if (water) {
        vec3 viewPos = viewPosition(texcoord, depth0);
        vec4 data = texture2D(colortex1, texcoord);
        vec3 n = decodeNormal(data.rg);
        vec4 surface = texture2D(colortex2, texcoord);
        vec3 up = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
        bool top = dot(n, up) > 0.5;
        vec3 groundBelow = viewPosition(texcoord, depth1);
        float waterDepth = max((gbufferModelViewInverse * vec4(viewPos - groundBelow, 0.0)).y, 0.0);
        vec2 bent = texcoord;
#ifdef WATER_REFRACTION
        vec2 slope = vec2(0.0);
        if (top) {
            vec3 worldPos = (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + cameraPosition;
            float dist = length(viewPos);
            slope = waterSlope(worldPos, dist, surface.gb * 2.0 - 1.0, waveRoom(waterDepth))
                + rippleSlope(worldPos, dist);
        }
        // What shows through is shifted by the waves alone (flat water shifts nothing), by as much as light bends
        // through the water between the surface and the ground, seen from this far away. gbuffers_water blended
        // the straight view in at 1 - alpha; the bent one takes its place. A bent read that lands on something in
        // front of the water would pull that into it: the straight one stays there.
        vec3 tilt = mat3(gbufferModelView) * vec3(slope.x, 0.0, slope.y);
        float thickness = clamp(length(groundBelow) - length(viewPos), 0.0, 4.0);
        vec2 shift = vec2(tilt.x * gbufferProjection[0][0], tilt.y * gbufferProjection[1][1])
            * thickness * 0.125 / max(-viewPos.z, 0.5);
        bent = clamp(texcoord + shift, 0.0, 1.0);
        if (texture2D(depthtex1, bent).r < depth0) {
            bent = texcoord;
        }
        color += (texture2D(colortex5, bent).rgb - texture2D(colortex5, texcoord).rgb) * (1.0 - surface.a);
#endif
        // Water takes red out of the light first, then green, as it does seen from inside: what shows through it
        // turns blue-green the further the light travels in it. gbuffers_water blended it in with one alpha for all
        // three colours; the hue is turned here, keeping its brightness.
        float path = clamp(length(groundBelow) - length(viewPos), 0.0, min(waterDepth * 3.0 + 0.5, 24.0));
        vec3 kept = exp(-path * vec3(0.07, 0.022, 0.018) * agWaterMood.x);
        kept = min(kept / max(dot(kept, vec3(0.2126, 0.7152, 0.0722)), 0.001), vec3(1.6));
        color += texture2D(colortex5, bent).rgb * (1.0 - surface.a) * (kept - 1.0);
#if !defined NETHER && !defined END
        // Light focused by the waves on the ground seen through the water: what shows through is the 1 - alpha share.
        if (top && depth1 < 1.0) {
            float below = (gbufferModelViewInverse * vec4(viewPos - groundBelow, 0.0)).y;
            color += color * (1.0 - surface.a) * causticLight(groundBelow, up, below, data.a);
        }
#endif
    }
    gl_FragData[0] = vec4(color, 1.0);
}
