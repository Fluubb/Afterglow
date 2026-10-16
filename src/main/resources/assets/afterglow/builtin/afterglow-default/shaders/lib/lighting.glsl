#ifndef LIGHTING_GLSL
#define LIGHTING_GLSL
#include "/lib/distort.glsl"
#include "/lib/sky.glsl"
// A program that includes this declares uniform sampler2D shadowtex0 first when SHADOWS is defined.

#ifdef SHADOWS
// Whether the sun reaches a point in the air (view space): one tap, no bias. 1 outside the shadow map.
float sunVisible(vec3 viewPos) {
    vec4 clip = shadowProjection * (shadowModelView * (gbufferModelViewInverse * vec4(viewPos, 1.0)));
    clip.xy = distortShadow(clip.xy);
    clip.z *= SHADOW_Z_SCALE;
    vec3 p = clip.xyz * 0.5 + 0.5;
    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0) {
        return 1.0;
    }
    return step(p.z - 0.0005, texture2D(shadowtex0, p.xy).r);
}
#endif

// How much sun a surface gets judged from its sky light alone: open sky is lit, a step under cover is not. Used past
// the shadow map's reach and when there is no shadow map at all.
float shadowFromSkyLight(float skyLight) {
    return smoothstep(0.8, 0.97, skyLight);
}

float shadowAt(vec3 viewPos, vec3 normal, float skyLight) {
#ifdef SHADOWS
    float distanceFade = smoothstep(shadowDistance * 0.8, shadowDistance, length(viewPos));
    vec3 offset = normal * (0.03 + length(viewPos) * 0.002);
    vec4 world = gbufferModelViewInverse * vec4(viewPos + offset, 1.0);
    vec4 clip = shadowProjection * (shadowModelView * world);
    clip.xy = distortShadow(clip.xy);
    clip.z *= SHADOW_Z_SCALE;
    vec3 p = clip.xyz * 0.5 + 0.5;
    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0) {
        return shadowFromSkyLight(skyLight);
    }
    float texel = 1.0 / float(shadowMapResolution);
    // More bias where the surface is nearly edge-on to the light, against acne stripes.
    float slope = 1.0 - clamp(dot(normal, normalize(shadowLightPosition)), 0.0, 1.0);
    float bias = 0.0002 + 0.0008 * slope;
    float lit = 0.0;
#if SHADOW_TAPS == 1
    lit = step(p.z - bias, texture2D(shadowtex0, p.xy).r);
#else
    float radius = SHADOW_TAPS >= 8 ? 1.6 : 1.0;
    for (int i = 0; i < SHADOW_TAPS; i++) {
        float r = sqrt((float(i) + 0.5) / float(SHADOW_TAPS)) * radius;
        float a = float(i) * 2.39996;
        vec2 o = vec2(cos(a), sin(a)) * r * texel;
        lit += step(p.z - bias, texture2D(shadowtex0, p.xy + o).r);
    }
    lit /= float(SHADOW_TAPS);
#endif
    return mix(lit, shadowFromSkyLight(skyLight), distanceFade);
#else
    return shadowFromSkyLight(skyLight);
#endif
}

// The colour of the sun (by day) or the moon (by night) as it reaches the ground. Black where there is neither.
vec3 directLight() {
#if defined NETHER || defined END
    return vec3(0.0);
#else
    vec3 sun = vec3(1.0, 0.92, 0.82) * agSunTint * agSunStrength * 3.0;
    sun = mix(sun, vec3(1.0, 0.55, 0.3) * agSunTint * agSunStrength * 2.0, duskAmount());
    vec3 moon = vec3(0.12, 0.15, 0.24) * agMoonStrength;
    return mix(moon, sun, dayAmount()) * (1.0 - rainStrength * 0.85);
#endif
}

// GGX highlight of the sun on a smooth surface, with Schlick's Fresnel.
float sunGlint(vec3 n, vec3 v, vec3 l, float roughness) {
    vec3 h = normalize(l + v);
    float nh = max(dot(n, h), 0.0);
    float a2 = roughness * roughness * roughness * roughness;
    float d = nh * nh * (a2 - 1.0) + 1.0;
    float distribution = a2 / (3.14159 * d * d);
    float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(h, v), 0.0), 5.0);
    return distribution * fresnel * max(dot(n, l), 0.0) * 0.25;
}

// How much of the sky, bounce and block light reaches the surface being shaded: deferred sets it from its ambient
// occlusion before it calls shade; everything else leaves it at 1.
float ambientOcclusion = 1.0;

vec3 shade(vec3 albedo, vec3 viewPos, vec3 normal, vec2 light, float sss, float emission) {
    // A light the player holds lights what is around them, losing a level a block as placed light does.
    float held = float(max(heldBlockLightValue, heldBlockLightValue2));
    light.x = max(light.x, clamp((held - length(viewPos)) / 15.0, 0.0, 1.0));
    float up = dot(normal, normalize(upPosition)) * 0.5 + 0.5;
    vec3 warm = mix(vec3(1.0, 0.95, 0.85), vec3(1.0, 0.62, 0.30), agBlockWarmth);
    vec3 block = warm * pow(light.x, 2.6) * 1.6;
    vec3 floorLight = vec3(0.006) + vec3(nightVision * 0.4);
#if defined NETHER
    // No sun and no sky light: a dim haze in the colour of the biome's fog lights everything a little.
    vec3 haze = mix(vec3(0.30, 0.20, 0.16), netherColor() * 6.0, 0.5);
    vec3 ambient = haze * agSkyStrength * (0.55 + 0.45 * up) * 0.22;
    return albedo * (ambient + block + floorLight) * ambientOcclusion + albedo * emission * 3.0;
#elif defined END
    vec3 ambient = vec3(0.16, 0.12, 0.22) * agSkyStrength * (0.55 + 0.45 * up) * 0.5;
    return albedo * (ambient + block + floorLight) * ambientOcclusion + albedo * emission * 3.0;
#else
    vec3 direct = directLight();
    vec3 l = normalize(shadowLightPosition);
    float nl = dot(normal, l);
    float diffuse = mix(max(nl, 0.0), 0.35 + 0.65 * abs(nl), sss * 0.7);
    // Leaves and grass let light through: seen against the sun they glow.
    float through = sss * pow(max(dot(normalize(viewPos), l), 0.0), 6.0) * 0.8;
    float skyAccess = smoothstep(0.05, 0.35, light.y);
    vec3 lit = direct * (diffuse + through) * shadowAt(viewPos, normal, light.y) * skyAccess;

    vec3 skyLight = skyColor(normalize(upPosition));
    // Half the sky's colour: shade is bluish, not blue.
    skyLight = mix(skyLight, vec3(dot(skyLight, vec3(0.2126, 0.7152, 0.0722))), 0.5);
    // Sky light falls off faster under cover than the light level does, so overhangs and tree shade read as shade.
    float open = light.y * light.y * light.y;
    vec3 ambient = skyLight * agSkyStrength * (0.3 + 0.7 * up) * open * 1.5;
    // Sunlight bounced off the ground lights faces that look down, warm by day.
    vec3 bounce = direct * vec3(1.0, 0.85, 0.7) * (1.0 - up) * open * 0.1;
    return albedo * (lit + (ambient + bounce + block + floorLight) * ambientOcclusion) + albedo * emission * 3.0;
#endif
}
#endif
