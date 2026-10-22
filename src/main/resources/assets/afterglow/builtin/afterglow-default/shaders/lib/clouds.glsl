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
#include "/lib/clouds/march.glsl"
#endif

// The clouds seen in a direction (view space) that lie nearer than sceneDistance: their colour, already multiplied by
// how much they cover and with the haze between them and the eye laid over it, and that cover in alpha. Blend as
// scene * (1 - alpha) + rgb.
vec4 cloudsTo(vec3 viewDir, float sceneDistance) {
#if defined NETHER || defined END || (CLOUDS != 2 && CLOUDS != 3)
    return vec4(0.0);
#else
    vec3 dir = mat3(gbufferModelViewInverse) * viewDir;
#if CLOUDS == 3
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
#endif
