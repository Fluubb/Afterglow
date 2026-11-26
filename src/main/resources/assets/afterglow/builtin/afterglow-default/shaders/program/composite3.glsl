#define SIMPLE_SHADOW
#define CLOUDS_NO_MARCH
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/sky.glsl"
#include "/lib/reflect.glsl"
#include "/lib/water.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
// The picture before the water was drawn (deferred1).
uniform sampler2D colortex5;
#include "/lib/lighting.glsl"
#include "/lib/underwater.glsl"
#include "/lib/view.glsl"
#include "/lib/caustics.glsl"
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
uniform sampler2D colortex6;
#endif
varying vec2 texcoord;
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
#include "/lib/raylight.glsl"
#endif

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (isEyeInWater != 1) {
        gl_FragData[0] = vec4(color, 1.0);
        return;
    }
    float depth0 = texture2D(depthtex0, texcoord).r;
    float depth1 = texture2D(depthtex1, texcoord).r;
    float material = floor(texture2D(colortex2, texcoord).r * 255.0 + 0.5);
    bool water = material == float(MAT_WATER) && depth0 < depth1 + 0.00001;
    vec3 seen = viewPosition(texcoord, depth0);
    float d = length(seen);
    vec3 dir = mat3(gbufferModelViewInverse) * normalize(seen);
    float eyeSky = float(eyeBrightnessSmooth.y) / 240.0;
#if !defined NETHER && !defined END && defined SHADOWS && VOLUMETRIC_LIGHT > 0
    float lit = rayLight() * 2.5;
#elif !defined NETHER && !defined END
    float lit = litWater(dir, d);
#else
    float lit = 0.0;
#endif
    // As bright as the underwater style and Haze Brightness say, and darker more than twelve blocks down.
    vec3 haze = underwaterColor(eyeSky) * mix(0.18, 1.0, lit) * agUnderMedium.y;
    haze *= exp(-max(waterSurfaceGuess() - cameraPosition.y - 12.0, 0.0) * 0.035 * agUnderMedium.z);
    if (water) {
        vec3 up = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
        if (abs(dot(decodeNormal(texture2D(colortex1, texcoord).rg), up)) > 0.5) {
            vec3 worldPos = (gbufferModelViewInverse * vec4(seen, 1.0)).xyz + cameraPosition;
            vec2 slope = waterSlope(worldPos, d, texture2D(colortex2, texcoord).gb * 2.0 - 1.0, 1.0);
            color = surfaceFromBelow(seen, mat3(gbufferModelView) * waterNormal(slope), colortex5, haze);
#if !defined NETHER && !defined END && VOLUMETRIC_LIGHT > 0
            color += directLight() * vec3(0.55, 0.9, 1.0) * agWaterTint * agUnderTint * shaftOnSurface(worldPos)
                * sunAt(worldPos - vec3(0.0, 0.2, 0.0)) * 0.12 * (0.4 + 0.6 * eyeSky) * smoothstep(0.5, 0.9, dir.y);
#endif
        }
    }
#if !defined NETHER && !defined END
    if (depth1 < 1.0 && !water) {
        vec4 ground = texture2D(colortex1, texcoord);
        color += color * causticLight(viewPosition(texcoord, depth1), decodeNormal(ground.rg),
            1.0 + (1.0 - ground.a) * 15.0, ground.a);
    }
#endif
    color *= exp(-d * vec3(0.07, 0.022, 0.018) * agWaterMood.x * agUnderMedium.x);
    color = mix(color, haze, 1.0 - exp(-d * 0.04 * agWaterMood.x));
#if !defined NETHER && !defined END
    vec3 sunInWater = directLight() * vec3(0.55, 0.9, 1.0) * agWaterTint * mix(vec3(1.0), agWaterColor, 0.5)
        * agUnderTint;
#if VOLUMETRIC_LIGHT > 0
    color += sunInWater * shaftsAlong(dir, d) * 0.05 * (0.4 + 0.6 * eyeSky);
#endif
    color += underwaterMotes(dir, d, sunInWater, haze);
#endif
    gl_FragData[0] = vec4(color, 1.0);
}
