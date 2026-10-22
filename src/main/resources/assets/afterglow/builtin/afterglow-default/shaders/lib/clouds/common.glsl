#ifndef CLOUDS_COMMON_GLSL
#define CLOUDS_COMMON_GLSL
#include "/lib/fog.glsl"
// What every cloud style shares: where the layer is, how the wind carries it, the curved sky it sits on and the haze
// between it and the eye.

uniform sampler2D noisetex;

// The world is taken as a planet this wide (in blocks, from its centre to its ground): the cloud layer is a shell
// around it, so far clouds curve down to the horizon instead of a flat plane stretching them to streaks.
const float CLOUD_EARTH_RADIUS = 60000.0;

// The height of the cloud layer: the game's own cloud height (192 when it gives none) moved by the Cloud Altitude
// option (agClouds.x).
float cloudAltitude() {
    float game = isnan(cloudHeight) ? 192.0 : cloudHeight;
    return game + agClouds.x;
}

// Seconds of game time, so the clouds move with the game's clock: smoothly from frame to frame, standing still when
// the clock does and jumping with it when the time is set. It repeats every hundred days, when they jump once.
float cloudTime() {
    return afterglowWorldSeconds;
}

// How far the wind has carried the clouds, in blocks: toward the Wind Direction option (agClouds.z, degrees from east
// toward south) at the Cloud Speed option (agClouds.y) times about two blocks a second.
vec2 cloudWind() {
    float a = radians(agClouds.z);
    return vec2(cos(a), sin(a)) * 2.1 * agClouds.y * cloudTime();
}

// Where a ray from the eye (at height eyeY, going up by dirY per block) meets the shell at a height: the nearer hit
// in x and the farther in y, -1 for none (behind the eye or missed). The squares of the radius are past what a float
// holds exactly, so both the constant term and the roots are written to keep only small numbers apart.
vec2 shellHits(float eyeY, float dirY, float altitude) {
    float R = CLOUD_EARTH_RADIUS;
    float b = (R + eyeY) * dirY;
    float c = (eyeY - altitude) * (eyeY + altitude + 2.0 * R);
    float disc = b * b - c;
    if (disc < 0.0) {
        return vec2(-1.0);
    }
    float q = -b - (b < 0.0 ? -1.0 : 1.0) * sqrt(disc);
    if (q == 0.0) {
        return vec2(-1.0);
    }
    float t0 = q;
    float t1 = c / q;
    vec2 t = vec2(min(t0, t1), max(t0, t1));
    if (t.x < 0.0) {
        t = vec2(t.y, -1.0);
    }
    return t.x < 0.0 ? vec2(-1.0) : t;
}

// A world point with its height measured above the curved ground instead of the flat one: the cloud layer follows the
// curve, so far along a ray a point at the layer's flat height lies below it.
vec3 onCurvedSky(vec3 worldPos) {
    float across = length(worldPos.xz - cameraPosition.xz);
    float height = length(vec2(across, worldPos.y + CLOUD_EARTH_RADIUS)) - CLOUD_EARTH_RADIUS;
    return vec3(worldPos.x, height, worldPos.z);
}

// How deep a layer of cloud with depth is, in blocks: ten, scaled by the Cloud Thickness option (agClouds.w).
float cloudDepth() {
    return 10.0 * agClouds.w;
}

// Where a ray from the eye (at height eyeY, going up by dirY per block) is inside the layer between the shells at
// heights bottom and top: from x to y along it, (-1, -1) for nowhere. From below, rays going down never reach it
// (they would meet it only on the far side of the world). The far end stops at 16000 blocks, where the haze has
// taken everything.
vec2 layerSpan(float eyeY, float dirY, float bottom, float top) {
    vec2 b = shellHits(eyeY, dirY, bottom);
    vec2 t = shellHits(eyeY, dirY, top);
    vec2 span;
    if (eyeY < bottom) {
        if (dirY <= 0.0 || b.x < 0.0) {
            return vec2(-1.0);
        }
        span = vec2(b.x, t.x);
    } else if (eyeY > top) {
        if (t.x < 0.0) {
            return vec2(-1.0);
        }
        span = vec2(t.x, b.x >= 0.0 ? b.x : t.y);
    } else {
        span = vec2(0.0, dirY > 0.0 ? t.x : (b.x >= 0.0 ? b.x : t.y));
    }
    if (span.y < 0.0 || span.x > 16000.0) {
        return vec2(-1.0);
    }
    return vec2(span.x, min(span.y, 16000.0));
}

// The haze between the eye and a cloud d blocks away, laid over the cloud's premultiplied colour and cover: the same
// air as the land's haze, but thinning far more slowly, since the land's reaches full by the render distance.
vec3 cloudHaze(vec3 premultiplied, float alpha, vec3 viewDir, float d) {
    float amount = 1.0 - exp(-d * 0.00045 * agFogDensity * (1.0 + 6.0 * rainStrength));
    return premultiplied * (1.0 - amount) + hazeColorTo(viewDir) * alpha * amount;
}
#endif
