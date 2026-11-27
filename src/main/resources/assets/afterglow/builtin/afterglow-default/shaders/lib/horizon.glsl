#ifndef HORIZON_GLSL
#define HORIZON_GLSL
// The far surface: beyond the loaded world the ground carries on, as a featureless shell at sea level on the planet
// the clouds sit on (lib/clouds/common.glsl), hazed like far land, out to that planet's own horizon. Far clouds
// stand behind it. Drawn on the sky by deferred2, and the loaded land's edge fades to its colour (applyFog).
// Included by lib/fog.glsl, after the amounts of haze it reads. Only with the Far Horizon option, in the overworld (HORIZON,
// lib/settings.glsl).
#ifdef HORIZON
// Must equal CLOUD_EARTH_RADIUS: one curve for the clouds and the ground under them.
const float HORIZON_RADIUS = 60000.0;
const float HORIZON_SEA = 63.0;

// The height the surface lies at: sea level, and never less than 4 blocks under the eye, so that from a ravine or
// a low shore it does not rise over the view.
float horizonLevel() {
    return min(HORIZON_SEA, cameraPosition.y - 4.0);
}

// How far along a ray from the eye (at height eyeY, above level, going up by dirY per block) the surface at a height
// is: -1 where the ray misses it. As shellHits: the squares of the radius are past what a float holds exactly, so
// the constant term and the root are written to keep only small numbers apart.
float horizonHit(float eyeY, float dirY, float level) {
    float b = (HORIZON_RADIUS + eyeY) * dirY;
    float c = (eyeY - level) * (eyeY + level + 2.0 * HORIZON_RADIUS);
    float disc = b * b - c;
    if (dirY >= 0.0 || disc < 0.0) {
        return -1.0;
    }
    return c / (sqrt(disc) - b);
}

// How much of a direction (world space) the surface covers: 0 above its edge, 1 below, over a few pixels of blend
// centred on the direction that grazes it, so the sky's low glows end on it softly and not on a ruled line.
float horizonCover(vec3 worldDir) {
    float level = horizonLevel();
    float c = (cameraPosition.y - level) * (cameraPosition.y + level + 2.0 * HORIZON_RADIUS);
    float edge = -sqrt(c) / (HORIZON_RADIUS + cameraPosition.y);
    return 1.0 - smoothstep(edge - 0.002, edge + 0.002, worldDir.y);
}

// The colour seen in a direction (viewDir in view space, worldDir the same in world space) where the surface may
// be: haze, the air's colour that way, above its edge; on it, far land under as much air as loaded land that far off
// is given, its fade at the edge of the loaded world included (fogAmountWorld), so the surface is never clearer
// than the land beside it: the haze, with a few per cent of a dark ground tone lit by the sky and the sun under it.
vec3 horizonColor(vec3 viewDir, vec3 worldDir, vec3 haze) {
    float cover = horizonCover(worldDir);
    if (cover <= 0.0) {
        return haze;
    }
    float level = horizonLevel();
    float t = horizonHit(cameraPosition.y, worldDir.y, level);
    if (t < 0.0) {
        // In the blend just over the edge the ray misses: as far as where it grazes.
        t = sqrt((cameraPosition.y - level) * (cameraPosition.y + level + 2.0 * HORIZON_RADIUS));
    }
    // With no haze at all (Fog Density 0) the far land still lies under the air's colour, not bare.
    float a = agFogDensity <= 0.0 ? 0.94 : fogAmountWorld(viewDir * t, worldDir * t, t);
    vec3 ground = (skyAmbient() + airSunlight() * max(sunHeight(), 0.0)) * vec3(0.05, 0.075, 0.085);
    return mix(haze, mix(ground, haze, min(a, 0.94)), cover);
}
#endif
#endif
