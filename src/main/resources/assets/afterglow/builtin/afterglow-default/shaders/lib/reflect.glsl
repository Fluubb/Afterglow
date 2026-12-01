#ifndef REFLECT_GLSL
#define REFLECT_GLSL
// What the water's surface reflects, shared by gbuffers_water (which draws the sky in it) and composite (which
// swaps in the scene where a screen-space ray finds it). Both must reach the same numbers.
#include "/lib/sky.glsl"
#if CLOUDS >= 2
#include "/lib/clouds.glsl"
#include "/lib/weather/high.glsl"
#endif

// The normal (world space) reflections on the water's top are worked out with: the waves flattened, and more so
// further away, where small waves seen at a grazing angle would only break the reflection into speckles; the full
// waves would throw the reflection around (the sun's glint keeps them). The rain's rings stay whole.
vec3 reflectionNormal(vec2 waveSlope, vec2 rippleSlope, float distance) {
    vec2 slope = waveSlope * 0.35 / (1.0 + distance * 0.03) + rippleSlope;
    return normalize(vec3(-slope.x, 1.0, -slope.y));
}

// How much of the light the water reflects rather than lets through: Schlick's Fresnel, capped (by the surface style)
// so that a view along the surface still shows some of the water's own colour instead of turning it into a mirror.
float waterFresnel(vec3 viewDir, vec3 normal) {
    float f = 0.02 + 0.98 * pow(1.0 - max(dot(-viewDir, normal), 0.0), 5.0);
    return min(f, agWaterLook.z) * agWaterMix.x;
}

// The sky seen in a direction (view space), with the sun and Afterglow's clouds in it, dimmed where little sky light
// reaches, reusing precomputed cloud base tint.
vec3 reflectedSkyBase(vec3 dir, float skyLight, vec3 cloudBaseTint) {
    vec3 rawSky = skyColor(dir);
    vec3 sky = rawSky * agSkyStrength + sunSeen(dir);
#if CLOUDS >= 2
    vec4 high = highCloud(dir);
    sky = sky * (1.0 - high.a) + high.rgb;
    vec4 clouds = cloudsInReflectionBase(dir, cloudBaseTint, rawSky);
    sky = sky * (1.0 - clouds.a) + clouds.rgb;
#endif
    // Water under an overhang or by a cliff (its sky light a level or two short of full) sees the cover overhead,
    // not open sky, in much of its reflection: it shows less of the sky.
    return sky * smoothstep(0.0, 0.6, skyLight) * (0.4 + 0.6 * pow(skyLight, 6.0));
}

// The sky seen in a direction (view space), with the sun and Afterglow's clouds in it, dimmed where little sky light
// reaches, reusing a precomputed skyAmbient().
vec3 reflectedSkyWith(vec3 dir, float skyLight, vec3 skyAmb) {
    vec3 rawSky = skyColor(dir);
    vec3 sky = rawSky * agSkyStrength + sunSeen(dir);
#if CLOUDS >= 2
    vec4 high = highCloud(dir);
    sky = sky * (1.0 - high.a) + high.rgb;
    vec4 clouds = cloudsInReflectionWith(dir, skyAmb, rawSky);
    sky = sky * (1.0 - clouds.a) + clouds.rgb;
#endif
    // Water under an overhang or by a cliff (its sky light a level or two short of full) sees the cover overhead,
    // not open sky, in much of its reflection: it shows less of the sky.
    return sky * smoothstep(0.0, 0.6, skyLight) * (0.4 + 0.6 * pow(skyLight, 6.0));
}

vec3 reflectedSky(vec3 dir, float skyLight) {
    return reflectedSkyWith(dir, skyLight, skyAmbient());
}
#endif
