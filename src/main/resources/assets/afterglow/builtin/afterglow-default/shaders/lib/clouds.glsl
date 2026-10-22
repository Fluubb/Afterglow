#ifndef CLOUDS_GLSL
#define CLOUDS_GLSL
// Afterglow's clouds: a layer around the curved sky at the game's cloud height (moved by Cloud Altitude), carried by
// the wind and lit by the sun. Each style lives in lib/clouds/; this picks the one the Cloud Style option (CLOUDS)
// asks for. Drawn by deferred1 over the sky and over land farther away than the clouds, and seen in water.
#include "/lib/clouds/common.glsl"
#if CLOUDS == 2
#include "/lib/clouds/soft.glsl"
#elif CLOUDS == 3
#include "/lib/clouds/blocky.glsl"
#define CLOUD_DENSITY(p, detail, stepSize) blockyDensity(p, detail, stepSize)
#ifndef CLOUDS_NO_MARCH
#include "/lib/clouds/march.glsl"
#endif
#endif

// The clouds seen in a direction (view space) that lie nearer than sceneDistance: their colour, already multiplied by
// how much they cover and with the haze between them and the eye laid over it, and that cover in alpha. Blend as
// scene * (1 - alpha) + rgb.
vec4 cloudsTo(vec3 viewDir, float sceneDistance) {
#if defined NETHER || defined END || (CLOUDS != 2 && CLOUDS != 3)
    return vec4(0.0);
#else
    vec3 dir = mat3(gbufferModelViewInverse) * viewDir;
#if CLOUDS == 3 && defined CLOUDS_NO_MARCH
    return vec4(0.0);
#elif CLOUDS == 3
    // Blocky: a layer with depth, marched from where the ray enters it (the eye itself when inside) to where it leaves.
    float bottom = cloudAltitude();
    vec2 span = layerSpan(cameraPosition.y, dir.y, bottom, bottom + cloudDepth());
    if (span.x < 0.0 || span.x > sceneDistance) {
        return vec4(0.0);
    }
    return marchClouds(viewDir, dir, span, sceneDistance);
#else
    // From below the layer, a ray going down meets it only on the far side of the world: no clouds there.
    if (cameraPosition.y < cloudAltitude() && dir.y <= 0.0) {
        return vec4(0.0);
    }
    // The layer where the ray first meets it; nothing to read if that is behind what the eye already sees.
    float t = shellHits(cameraPosition.y, dir.y, cloudAltitude()).x;
    if (t < 0.0 || t > sceneDistance) {
        return vec4(0.0);
    }
    vec2 at = cameraPosition.xz + dir.xz * t;
    // How many blocks one pixel spans where the ray meets the layer, larger where it meets it at a glancing angle.
    float footprint = t * 2.0 / viewHeight / gbufferProjection[1][1] / max(abs(dir.y), 0.02);
    float density = softCover(at, footprint);
    if (density <= 0.0) {
        return vec4(0.0);
    }
    vec3 color = softLight(viewDir, at, density, footprint, step(cloudAltitude(), cameraPosition.y));
    // The layer thins away as the eye reaches its height, rather than a sheet seen edge-on cutting the view in two.
    float alpha = density * smoothstep(0.0, 12.0, abs(cameraPosition.y - cloudAltitude()));
    return vec4(cloudHaze(color * alpha, alpha, viewDir, t), alpha);
#endif
#endif
}

// The clouds seen in a direction with nothing in front of them.
vec4 cloudsTo(vec3 viewDir) {
    return cloudsTo(viewDir, 1e9);
}

// The clouds as water and puddles show them: cheaply. Soft clouds are drawn as usual; clouds with depth are read once
// where the ray meets the middle of their layer, as how much of the sky round that point they cover, lit by the sun
// and the sky without a march through them.
vec4 cloudsInReflection(vec3 viewDir) {
#if CLOUDS == 3 && !defined NETHER && !defined END
    vec3 dir = mat3(gbufferModelViewInverse) * viewDir;
    float middle = cloudAltitude() + cloudDepth() * 0.5;
    if (cameraPosition.y < middle && dir.y <= 0.0) {
        return vec4(0.0);
    }
    float t = shellHits(cameraPosition.y, dir.y, middle).x;
    if (t < 0.0 || t > 16000.0) {
        return vec4(0.0);
    }
    // Read as coverage (a step far larger than a cell), so the reflection is soft, as the water's ripples blur it.
    float density = blockyDensity(onCurvedSky(cameraPosition + dir * t), 0.0, 1e3);
    if (density <= 0.0) {
        return vec4(0.0);
    }
    vec3 color = (cloudSunLight() * 0.8 + cloudSkyLight() * 0.7) * agCloudTint;
    float alpha = density * 0.9;
    return vec4(cloudHaze(color * alpha, alpha, viewDir, t), alpha);
#else
    return cloudsTo(viewDir);
#endif
}
#endif
