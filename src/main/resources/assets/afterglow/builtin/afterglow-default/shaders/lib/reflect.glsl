#ifndef REFLECT_GLSL
#define REFLECT_GLSL
// What the water's surface reflects, shared by gbuffers_water (which draws the sky in it) and composite (which
// swaps in the scene where a screen-space ray finds it). Both must reach the same numbers.
#include "/lib/sky.glsl"
#if CLOUDS == 2
#include "/lib/clouds.glsl"
#endif

// The normal reflections are worked out with: the waves' normal, flattened toward the surface's own. The full waves
// would throw the reflection around, most of all near the camera; the sun's glint keeps them.
vec3 calmNormal(vec3 waveNormal, vec3 flatNormal) {
    return normalize(mix(flatNormal, waveNormal, 0.35));
}

// How much of the light the water reflects rather than lets through: Schlick's Fresnel, capped so that a view along
// the surface still shows some of the water's own colour instead of turning it into a mirror.
float waterFresnel(vec3 viewDir, vec3 normal) {
    float f = 0.02 + 0.98 * pow(1.0 - max(dot(-viewDir, normal), 0.0), 5.0);
    return min(f, 0.6);
}

// The sky seen in a direction (view space), with Afterglow's clouds in it, dimmed where little sky light reaches.
vec3 reflectedSky(vec3 dir, float skyLight) {
    vec3 sky = skyColor(dir) * agSkyStrength;
#if CLOUDS == 2
    vec4 clouds = cloudsTo(dir);
    sky = sky * (1.0 - clouds.a) + clouds.rgb;
#endif
    return sky * smoothstep(0.0, 0.6, skyLight);
}
#endif
