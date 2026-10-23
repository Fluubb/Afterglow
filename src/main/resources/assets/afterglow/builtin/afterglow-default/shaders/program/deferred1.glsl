#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"
#include "/lib/rain.glsl"
#if CLOUDS >= 2
#include "/lib/clouds.glsl"
#endif
varying vec2 texcoord;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

#if AO_SAMPLES > 0 || (defined SHADOWS && SHADOW_TAPS > 1)
#define SMOOTHED
// Ambient occlusion and the soft shadow, worked out by deferred with a 4x4 pattern: averaged here over a 4x4 window,
// which holds each step of the pattern once, leaving out what lies at a very different depth or faces another way so
// neither bleeds across an edge.
uniform sampler2D colortex6;

float linearDepth(float depth) {
    float z = depth * 2.0 - 1.0;
    return -(gbufferProjectionInverse[2].z * z + gbufferProjectionInverse[3].z)
        / (gbufferProjectionInverse[2].w * z + gbufferProjectionInverse[3].w);
}

// Ambient occlusion in x, the share of sunlight in y.
vec2 smoothedLight(float depth, vec3 normal) {
    vec2 px = 1.0 / vec2(viewWidth, viewHeight);
    float centre = linearDepth(depth);
    vec2 sum = vec2(0.0);
    float weights = 0.0;
    for (int y = -2; y < 2; y++) {
        for (int x = -2; x < 2; x++) {
            vec2 uv = texcoord + vec2(float(x), float(y)) * px;
            float facing = max(dot(decodeNormal(texture2D(colortex1, uv).rg), normal), 0.0);
            float w = facing * facing / (1.0 + abs(linearDepth(texture2D(depthtex0, uv).r) - centre) * 8.0 / (1.0 + centre * 0.05));
            sum += texture2D(colortex6, uv).rb * w;
            weights += w;
        }
    }
    return weights > 0.0 ? sum / weights : texture2D(colortex6, texcoord).rb;
}
#endif

// colortex5 keeps the picture as it is before the water is drawn: composite reads it for what shows through the
// water, bent by refraction from above and by the surface's window from below.
/* DRAWBUFFERS:05 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    vec4 material = texture2D(colortex2, texcoord);
    float depth = texture2D(depthtex0, texcoord).r;
    if (material.a > 0.5 && depth < 1.0) {
        vec4 data = texture2D(colortex1, texcoord);
        vec3 viewPos = viewPosition(texcoord, depth);
        vec3 normal = decodeNormal(data.rg);
        // Rain darkens the ground under open sky and leaves puddles on flat tops; plants and lights stay dry.
        float wet = 0.0;
        float puddle = 0.0;
        if (wetness > 0.0 && material.b < 0.5 && material.g < 0.5) {
            vec3 worldPos = (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + cameraPosition;
            wet = wetAmount(data.a);
            puddle = puddleAmount(worldPos, mat3(gbufferModelViewInverse) * normal, data.a);
            color *= mix(1.0, 0.6, wet) * mix(1.0, 0.8, puddle);
        }
#ifdef SMOOTHED
        vec2 smoothed = smoothedLight(depth, normal);
#if AO_SAMPLES > 0
        ambientOcclusion = max(1.0 - (1.0 - smoothed.x) * agLightMix.z, 0.0);
#endif
#if defined SHADOWS && SHADOW_TAPS > 1
        filteredSunlight = smoothed.y;
#endif
#endif
        vec3 albedo = color;
        color = shade(color, viewPos, normal, data.ba, material.b, material.g);
        if (floor(material.r * 255.0 + 0.5) == float(MAT_METAL)) {
            // Metal reflects in its own colour: a sun highlight and a share of the sky, both tinted by the block.
            vec3 v = normalize(viewPos);
            float fresnel = pow(1.0 - max(dot(-v, normal), 0.0), 5.0);
            vec3 sky = skyColor(reflect(v, normal)) * agSkyStrength * data.a * data.a;
            color = mix(color, sky * albedo * 2.0, 0.2 + 0.4 * fresnel);
            color += directLight() * albedo * 10.0 * sunGlint(normal, -v, normalize(shadowLightPosition), 0.4)
                * shadowAt(viewPos, normal, data.a);
        }
        if (wet > 0.0) {
            // Wet ground shines with the sky; a puddle is a mirror, flat whatever the block under it.
            vec3 n = puddle > 0.0 ? mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0) : normal;
            vec3 v = normalize(viewPos);
            float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, n), 0.0), 5.0);
            vec3 sky = skyColor(reflect(v, n)) * agSkyStrength + sunSeen(reflect(v, n));
            color = mix(color, sky, fresnel * (wet * 0.3 + puddle * 0.7));
        }
        color = applyFog(color, viewPos, data.a);
#if CLOUDS >= 2
        // Clouds nearer than the land (far hills under a low layer, everything below when flying above it) cover it.
#ifdef CLOUDS_FROM_HISTORY
        vec4 clouds = cloudsUpsampled(texcoord, length(viewPos));
#else
        vec4 clouds = cloudsTo(normalize(viewPos), length(viewPos));
#endif
        color = color * (1.0 - clouds.a) + clouds.rgb;
#endif
    }
    else if (depth >= 1.0) {
        vec3 dir = normalize(viewPosition(texcoord, 1.0));
        // The game's sky is a flat disc that ends a little above the horizon: from high up the sky just below the
        // horizon is never drawn and keeps the colour the picture was cleared to, the game's own pale fog colour.
        // Show the sky there instead.
        if (dot(dir, normalize(upPosition)) < 0.1 && all(lessThan(abs(color - fogColor), vec3(0.002)))) {
            color = skyColor(dir) * agSkyStrength;
        }
#if CLOUDS >= 2 && defined CLOUDS_FROM_HISTORY
        vec4 clouds = cloudsUpsampled(texcoord, 1e9);
        color = color * (1.0 - clouds.a) + clouds.rgb;
#elif CLOUDS >= 2
        vec4 clouds = cloudsTo(dir);
        color = color * (1.0 - clouds.a) + clouds.rgb;
#endif
    }
    gl_FragData[0] = vec4(color, 1.0);
    gl_FragData[1] = vec4(color, 1.0);
}
