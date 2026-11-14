#define SIMPLE_SHADOW
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/sky.glsl"
#include "/lib/fog.glsl"
#include "/lib/lighting.glsl"
#include "/lib/view.glsl"
uniform sampler2D colortex0;
uniform sampler2D depthtex0;
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0 && !defined NETHER && !defined END
// The sunlight along each view ray, from deferred, in its green channel.
uniform sampler2D colortex6;
#endif
varying vec2 texcoord;
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0 && !defined NETHER && !defined END
#include "/lib/raylight.glsl"

// Light scattered toward the eye by the air between it and what it sees: deferred marched the view ray through the
// shadow map, so beams form where trees, cliffs or cave mouths block the sun. Strongest looking toward the sun, and
// around sunrise and sunset.
vec3 volumetricLight(vec3 viewPos) {
    float lit = rayLight();
    float distance = min(length(viewPos), shadowDistance * 0.9);
    vec3 dir = normalize(viewPos);
    // Henyey-Greenstein with g = 0.65: most of the light goes on forward, toward an eye looking at the sun.
    const float G = 0.65;
    float cosine = dot(dir, normalize(shadowLightPosition));
    float phase = (1.0 - G * G) / (12.566 * pow(1.0 + G * G - 2.0 * G * cosine, 1.5));
    // The same air as the haze (lib/fog.glsl): thicker low down and in hot, dusty places, clearer in the cold. Rain
    // thickens it while its clouds take most of the sunlight away (directLight).
    float density = isEyeInWater == 1 ? 0.04 : 0.002 * (1.0 + 1.5 * duskAmount()) * (1.0 - 0.4 * rainStrength)
        * (1.0 + 0.4 * agHot - 0.3 * agCold);
    density *= isEyeInWater == 1 ? 1.0 : hazeHeightShare(mat3(gbufferModelViewInverse) * dir * distance);
    vec3 tint = isEyeInWater == 1 ? vec3(0.2, 0.6, 0.7) * agWaterTint : vec3(1.0);
    // None from a light right on the horizon: the shadow map then turns each ridge's shadow into a flat sheet
    // through the air, and the lit air above it shows as a hard line across the land.
    float lightUp = dot(normalize(shadowLightPosition), normalize(upPosition));
    float fromHorizon = isEyeInWater == 1 ? 1.0 : smoothstep(0.0, 0.06, lightUp);
    return directLight() * tint * lit * phase * 0.5 * (1.0 - exp(-distance * density)) * agFogDensity * agAirMix.x
        * fromHorizon;
}
#endif

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    float depth0 = texture2D(depthtex0, texcoord).r;
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0 && !defined NETHER && !defined END
    // Under water, the stylised shafts in composite4 take their place.
    if (isEyeInWater != 1) {
        color += volumetricLight(viewPosition(texcoord, depth0));
    }
#endif
    if (isEyeInWater == 2) {
        // In lava: a glowing orange that closes in within a block or two.
        float d = length(viewPosition(texcoord, depth0));
        color = mix(color, vec3(1.6, 0.42, 0.06), clamp(0.55 + 0.45 * (1.0 - exp(-d * 0.9)), 0.0, 1.0));
    } else if (isEyeInWater == 3) {
        // In powder snow: white, with a little left close by.
        float d = length(viewPosition(texcoord, depth0));
        color = mix(color, vec3(0.7, 0.75, 0.8), clamp(0.5 + 0.5 * (1.0 - exp(-d * 1.5)), 0.0, 1.0));
    }
    float dim = max(blindness, darknessFactor);
    if (dim > 0.0) {
        float d = length(viewPosition(texcoord, depth0));
        color *= mix(1.0, exp(-d * 0.35), dim);
    }
    gl_FragData[0] = vec4(color, 1.0);
}
