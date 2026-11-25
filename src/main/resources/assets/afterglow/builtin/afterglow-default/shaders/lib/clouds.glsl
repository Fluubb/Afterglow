#ifndef CLOUDS_GLSL
#define CLOUDS_GLSL
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/march.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.
// Afterglow's clouds: a layer around the curved sky at the game's cloud height (moved by Cloud Altitude), carried by
// the wind and lit by the sun. Each style lives in lib/clouds/; this picks the one the Cloud Style option (CLOUDS)
// asks for. Drawn by deferred1 over the sky and over land farther away than the clouds, and seen in water.
#include "/lib/clouds/common.glsl"
// Where Cumulus is marched at low resolution (CLOUD_LOWRES), only the march marches it (Afterglow's cloudmarch pass;
// CLOUD_MARCHER in its GLSL original, deferred1_a, kept in Afterglow's src/passfixtures/cloudmarch); deferred1
// and composite read the history it is built up into (lib/clouds/temporal.glsl) instead.
#if CLOUDS == 4 && defined CLOUD_LOWRES && !defined CLOUD_MARCHER && !defined CLOUDS_NO_MARCH && !defined NETHER && !defined END
#define CLOUDS_FROM_HISTORY
#endif
#if CLOUDS == 2
#include "/lib/clouds/soft.glsl"
#elif CLOUDS == 3
#include "/lib/clouds/blocky.glsl"
#define CLOUD_DENSITY(p, detail, stepSize) blockyDensity(p, detail, stepSize)
#define CLOUD_STYLE_SIGMA 0.30
#define CLOUD_LIGHT_REACH 1.25
#ifndef CLOUDS_NO_MARCH
#include "/lib/clouds/blockymarch.glsl"
#endif
#elif CLOUDS == 4
#include "/lib/clouds/cumulus.glsl"
#define CLOUD_DENSITY(p, detail, stepSize) cumulusDensity(p, detail, stepSize)
#define CLOUD_HEIGHT_IN(p) cumulusHeightIn(p)
#define CLOUD_STYLE_SIGMA 0.3
#define CLOUD_LIGHT_REACH 2.2
#define CLOUD_NEAR_CLEAR
#define CLOUD_AIR
#if CLOUD_QUALITY >= 3
#define CLOUD_LIGHT_DETAIL_READS 2
#endif
#define CLOUD_FAR_FADE
#define CLOUD_FAR CUMULUS_FAR
#define CLOUD_LIGHTNING
#define CLOUD_AFTERGLOW_SHADED
#define CLOUD_SUN_BY_HEIGHT
// From High up the march leaps through clear air and takes fine steps where there is cloud, so far clouds keep
// their edges (lib/clouds/march.glsl).
#if CLOUD_QUALITY >= 3
#define CLOUD_ADAPTIVE
#define CLOUD_EMPTY(p) cumulusEmpty(p)
#endif
// Giants are lit across their whole width: three more reads toward the sun, to about a thousand blocks.
#ifdef CUMULUS_GIANTS
#define CLOUD_LIGHT_FAR_READS 3
#define CLOUD_LIGHT_FAR_WEIGHT 0.12
#endif
#ifdef CLOUDS_FROM_HISTORY
#include "/lib/clouds/temporal.glsl"
#elif !defined CLOUDS_NO_MARCH && !defined CLOUD_LOWRES || defined CLOUD_MARCHER
#include "/lib/clouds/march.glsl"
#endif
#endif

// The clouds seen in a direction (view space) that lie nearer than sceneDistance: their colour, already multiplied by
// how much they cover and with the haze between them and the eye laid over it, and that cover in alpha. Blend as
// scene * (1 - alpha) + rgb.
vec4 cloudsTo(vec3 viewDir, float sceneDistance) {
#if defined NETHER || defined END || (CLOUDS != 2 && CLOUDS != 3 && CLOUDS != 4)
    return vec4(0.0);
#else
    vec3 dir = mat3(gbufferModelViewInverse) * viewDir;
#if CLOUDS >= 3 && defined CLOUDS_NO_MARCH
    return vec4(0.0);
#elif defined CLOUDS_FROM_HISTORY
    // Cumulus from the history: read where this direction lands on the screen.
    vec4 clip = gbufferProjection * vec4(viewDir, 1.0);
    if (clip.w <= 0.0) {
        return vec4(0.0);
    }
    return cloudsUpsampled(clip.xy / clip.w * 0.5 + 0.5, sceneDistance);
#elif CLOUDS == 4
    // Cumulus: a layer from the bases up to the tallest tower, marched as Blocky is, as far as Cumulus Distance.
    // In two stretches: the low layer, where the puffs and ordinary towers are, marched finely as ever; and where
    // giants can stand, the deep layer above it, in steps of its own. The nearer stretch along the ray goes first.
    float reach = min(sceneDistance, CUMULUS_FAR);
#ifdef CLOUD_ADAPTIVE
    // Where the march's steps follow the clouds it leaps through the empty height above them by itself: one stretch
    // through the whole layer, with no join part-way up a giant.
    vec2 span = layerSpan(cameraPosition.y, dir.y, cloudAltitude(), cumulusLayerTop());
#else
    vec2 span = layerSpan(cameraPosition.y, dir.y, cloudAltitude(), cumulusLowTop());
#endif
    if (span.x > reach) {
        span = vec2(-1.0);
    }
    span.y = min(span.y, CUMULUS_FAR);
    vec2 high = vec2(-1.0);
#if defined CUMULUS_GIANTS && !defined CLOUD_ADAPTIVE
    if (cumulusLayerTop() > cumulusLowTop() + 1.0) {
        high = layerSpan(cameraPosition.y, dir.y, cumulusLowTop(), cumulusLayerTop());
        if (high.x > reach) {
            high = vec2(-1.0);
        }
        high.y = min(high.y, CUMULUS_FAR);
    }
#endif
    if (span.x < 0.0 && high.x < 0.0) {
        return vec4(0.0);
    }
    bool highFirst = high.x >= 0.0 && (span.x < 0.0 || high.x < span.x);
    return marchClouds(viewDir, dir, highFirst ? high : span, highFirst ? span : high, sceneDistance);
#elif CLOUDS == 3
    // Blocky: a layer with depth, marched from where the ray enters it (the eye itself when inside) to where it leaves
    // (lib/clouds/blockymarch.glsl).
    float bottom = cloudAltitude();
    vec2 span = layerSpan(cameraPosition.y, dir.y, bottom, bottom + cloudDepth());
    if (span.x < 0.0 || span.x > sceneDistance) {
        return vec4(0.0);
    }
    return marchBlocky(viewDir, dir, span, sceneDistance);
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

// The clouds as water and puddles show them: cheaply. Soft clouds are drawn as usual; clouds with depth (Blocky,
// Cumulus) are read once
// where the ray meets the middle of their layer, as how much of the sky round that point they cover, lit by the sun
// and the sky without a march through them.
vec4 cloudsInReflectionBase(vec3 viewDir, vec3 baseLightTint, vec3 rawSky) {
#if CLOUDS >= 3 && !defined NETHER && !defined END
    vec3 dir = mat3(gbufferModelViewInverse) * viewDir;
#if CLOUDS == 4
    float middle = cloudAltitude() + 20.0;
#else
    float middle = cloudAltitude() + cloudDepth() * 0.5;
#endif
    if (cameraPosition.y < middle && dir.y <= 0.0) {
        return vec4(0.0);
    }
    float t = shellHits(cameraPosition.y, dir.y, middle).x;
    if (t < 0.0 || t > 16000.0) {
        return vec4(0.0);
    }
    // Read as coverage (a step far larger than a cell), so the reflection is soft, as the water's ripples blur it.
#if CLOUDS == 4
    float density = cumulusDensity(onCurvedSky(cameraPosition + dir * t), 0.0, 1e3);
#elif defined CLOUDS_NO_MARCH
    vec3 cloudPos = onCurvedSky(cameraPosition + dir * t);
    float v = (cloudPos.y - cloudAltitude()) / cloudDepth();
    float density = blockyShare(cloudPos.xz) * step(0.0, v) * step(v, 1.0) * 0.85;
#else
    float density = blockyDensity(onCurvedSky(cameraPosition + dir * t), 0.0, 1e3);
#endif
    if (density <= 0.0) {
        return vec4(0.0);
    }
    float alpha = density * 0.9;
    return vec4(cloudHazeFromSky(baseLightTint * alpha, alpha, viewDir, t, rawSky), alpha);
#else
    return cloudsTo(viewDir);
#endif
}

vec4 cloudsInReflectionWith(vec3 viewDir, vec3 skyAmb, vec3 rawSky) {
#if CLOUDS >= 3 && !defined NETHER && !defined END
    return cloudsInReflectionBase(viewDir, cloudBaseLightWith(skyAmb) * agCloudTint, rawSky);
#else
    return cloudsTo(viewDir);
#endif
}

vec4 cloudsInReflection(vec3 viewDir) {
    return cloudsInReflectionWith(viewDir, skyAmbient(), skyColor(viewDir));
}
#endif
