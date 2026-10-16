#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/sky.glsl"
#include "/lib/rain.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
#ifdef WATER_REFRACTION
uniform sampler2D colortex5;
#endif
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
uniform sampler2D shadowtex0;
#include "/lib/lighting.glsl"
#endif
varying vec2 texcoord;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

vec3 toScreen(vec3 viewPos) {
    vec4 clip = gbufferProjection * vec4(viewPos, 1.0);
    return clip.xyz / clip.w * 0.5 + 0.5;
}

#if WATER_REFLECTIONS > 0
// Marches the reflected ray in view space and tests it against the depth buffer; alpha 0 when nothing is hit.
vec4 screenReflection(vec3 viewPos, vec3 dir) {
    const int STEPS = WATER_REFLECTIONS == 1 ? 12 : 32;
    float stepLength = max(length(viewPos), 4.0) / float(STEPS) * 1.5;
    // A different start along the first step on each pixel and frame: the banding of the steps becomes noise, which
    // the temporal upscaler averages away.
    float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy + float(frameCounter % 64) * 5.588,
        vec2(0.06711056, 0.00583715))));
    vec3 p = viewPos + dir * stepLength * noise;
    for (int i = 0; i < STEPS; i++) {
        p += dir * stepLength;
        vec3 s = toScreen(p);
        if (s.x < 0.0 || s.x > 1.0 || s.y < 0.0 || s.y > 1.0 || s.z > 1.0) {
            break;
        }
        float sceneDepth = texture2D(depthtex1, s.xy).r;
        if (s.z > sceneDepth && sceneDepth < 1.0) {
            // Halve the last step a few times to find where the ray crossed the surface.
            vec3 back = -dir * stepLength;
            for (int j = 0; j < 4; j++) {
                back *= 0.5;
                vec3 q = toScreen(p + back);
                if (q.z > texture2D(depthtex1, q.xy).r) {
                    p += back;
                }
            }
            s = toScreen(p);
            float edge = min(min(s.x, 1.0 - s.x), min(s.y, 1.0 - s.y));
            return vec4(texture2D(colortex0, s.xy).rgb, smoothstep(0.0, 0.08, edge));
        }
    }
    return vec4(0.0);
}
#endif

#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
// Light scattered toward the eye by the air between it and what it sees: the view ray is marched through the
// shadow map, so beams form where trees, cliffs or cave mouths block the sun. Strongest looking toward the sun, and
// around sunrise and sunset; thicker under water.
vec3 volumetricLight(vec3 viewPos) {
    float distance = min(length(viewPos), shadowDistance * 0.9);
    vec3 dir = normalize(viewPos);
    float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy + float(frameCounter % 64) * 5.588,
        vec2(0.06711056, 0.00583715))));
    float stepLength = distance / float(VOLUMETRIC_LIGHT);
    float lit = 0.0;
    for (int i = 0; i < VOLUMETRIC_LIGHT; i++) {
        lit += sunVisible(dir * stepLength * (float(i) + noise));
    }
    lit /= float(VOLUMETRIC_LIGHT);
    // Henyey-Greenstein with g = 0.65: most of the light goes on forward, toward an eye looking at the sun.
    const float G = 0.65;
    float cosine = dot(dir, normalize(shadowLightPosition));
    float phase = (1.0 - G * G) / (12.566 * pow(1.0 + G * G - 2.0 * G * cosine, 1.5));
    float density = isEyeInWater == 1 ? 0.04 : 0.002 * (1.0 + 1.5 * duskAmount()) * (1.0 - 0.8 * rainStrength);
    vec3 tint = isEyeInWater == 1 ? vec3(0.2, 0.6, 0.7) * agWaterTint : vec3(1.0);
    return directLight() * tint * lit * (0.02 + phase * 0.5) * (1.0 - exp(-distance * density)) * agFogDensity;
}
#endif

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    float depth0 = texture2D(depthtex0, texcoord).r;
    float depth1 = texture2D(depthtex1, texcoord).r;
    float material = floor(texture2D(colortex2, texcoord).r * 255.0 + 0.5);
    bool water = material == float(MAT_WATER) && depth0 < depth1 + 0.00001;
#if WATER_REFLECTIONS > 0
    // Puddles reflect the scene too: deferred found the same puddles from the same values.
    if (!water && wetness > 0.0 && depth0 == depth1 && depth0 < 1.0) {
        vec4 data = texture2D(colortex1, texcoord);
        vec3 viewPos = viewPosition(texcoord, depth0);
        vec3 worldPos = (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + cameraPosition;
        float puddle = puddleAmount(worldPos, mat3(gbufferModelViewInverse) * decodeNormal(data.rg), data.a);
        if (puddle > 0.0) {
            vec3 n = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
            vec3 v = normalize(viewPos);
            vec4 hit = screenReflection(viewPos, reflect(v, n));
            float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, n), 0.0), 5.0);
            color = mix(color, hit.rgb, hit.a * fresnel * puddle);
        }
    }
#endif
    if (water) {
        vec3 viewPos = viewPosition(texcoord, depth0);
        vec4 data = texture2D(colortex1, texcoord);
        vec3 n = decodeNormal(data.rg);
#ifdef WATER_REFRACTION
        // Shift what shows through the water by the waves: add the difference between the ground seen bent and
        // seen straight, so the water's own colour and depth stay as gbuffers_water drew them.
        vec2 bent = clamp(texcoord + n.xy * 0.02, 0.0, 1.0);
        color += (texture2D(colortex5, bent).rgb - texture2D(colortex5, texcoord).rgb) * 0.6;
#endif
#if WATER_REFLECTIONS > 0
        vec3 v = normalize(viewPos);
        vec4 hit = screenReflection(viewPos, reflect(v, n));
        float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, n), 0.0), 5.0);
        color = mix(color, hit.rgb, hit.a * fresnel);
#endif
    }
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
    color += volumetricLight(viewPosition(texcoord, depth0));
#endif
    if (isEyeInWater == 1) {
        // Water takes red out of the light first, then green: far things turn blue-green before they fade.
        float d = length(viewPosition(texcoord, depth0));
        color *= exp(-d * vec3(0.12, 0.035, 0.025));
        color = mix(color, vec3(0.004, 0.03, 0.05) * agWaterTint * (0.3 + 0.7 * float(eyeBrightnessSmooth.y) / 240.0),
            1.0 - exp(-d * 0.06));
    } else if (isEyeInWater == 2) {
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
