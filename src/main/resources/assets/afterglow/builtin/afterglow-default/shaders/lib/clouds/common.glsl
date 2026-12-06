#ifndef CLOUDS_COMMON_GLSL
#define CLOUDS_COMMON_GLSL
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/clouds.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.
#include "/lib/fog.glsl"
// What every cloud style shares: where the layer is, how the wind carries it, the curved sky it sits on and the haze
// between it and the eye.

#ifndef NOISETEX_DECLARED
#define NOISETEX_DECLARED
uniform sampler2D noisetex;
#endif

// The world is taken as a planet this wide (in blocks, from its centre to its ground): the cloud layer is a shell
// around it, so far clouds curve down to the horizon instead of a flat plane stretching them to streaks.
const float CLOUD_EARTH_RADIUS = 60000.0;

// The height of the cloud layer: the game's own cloud height (192 when it gives none) moved by the Cloud Altitude
// option (agClouds.x). Cumulus adds the day's base (agCloudBase): a cumulus base is where rising air cools to its
// dew point, so it climbs as the day warms the ground and the spread between temperature and dew point grows.
float cloudAltitude() {
    float game = isnan(cloudHeight) ? 192.0 : cloudHeight;
#if CLOUDS == 4
    return game + agClouds.x + agCloudBase;
#else
    return game + agClouds.x;
#endif
}

// Seconds of game time, so the clouds move with the game's clock: smoothly from frame to frame and standing still when
// the clock does. When the time is set it runs straight on (FrameStates.smoothWorldSeconds), so the clouds neither leap
// nor are all born again; they change with the new hour as their lives run out. It repeats every hundred days, when
// they jump once.
float cloudTime() {
    return afterglowWorldSeconds;
}

// Where the clouds' patterns are read, as an offset from a world point (xz), in blocks: back against the way the wind
// has carried them, so they travel toward the Wind Direction option (agClouds.z, degrees from east toward south), as
// the water's waves and the mist's patches do, at the Cloud Speed option (agClouds.y) times about two blocks a second.
// Normalised, it points upwind: the way the clouds come from.
vec2 cloudWind() {
    float a = radians(agClouds.z);
    return -vec2(cos(a), sin(a)) * 2.1 * agClouds.y * cloudTime();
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

// How deep a layer of cloud with depth is, in blocks: fifteen, scaled by the Cloud Thickness option (agClouds.w).
float cloudDepth() {
    return 15.0 * agClouds.w;
}

// Where a ray from the eye (at height eyeY, going up by dirY per block) is inside the layer between the shells at
// heights bottom and top: from x to y along it, (-1, -1) for nowhere. From below, rays going down never reach it
// (they would meet it only on the far side of the world), but for Cumulus where there is a far surface
// (lib/horizon.glsl, which lib/fog.glsl includes): there a ray that goes down yet passes over the surface's edge
// carries on to the layer beyond, where the curve brings it down, so far clouds run on down to the horizon and
// stand behind it; one that meets the surface meets it before any cloud, and has none. The far end stops at 16000
// blocks, where the haze has taken everything.
vec2 layerSpan(float eyeY, float dirY, float bottom, float top) {
    vec2 b = shellHits(eyeY, dirY, bottom);
    vec2 t = shellHits(eyeY, dirY, top);
    vec2 span;
    if (eyeY < bottom) {
#if defined HORIZON && CLOUDS == 4
        if (b.x < 0.0 || (dirY <= 0.0 && horizonHit(eyeY, dirY, min(HORIZON_SEA, eyeY - 4.0)) >= 0.0)) {
            return vec2(-1.0);
        }
#else
        if (dirY <= 0.0 || b.x < 0.0) {
            return vec2(-1.0);
        }
#endif
        span = vec2(b.x, t.x);
    } else if (eyeY > top) {
        if (t.x < 0.0) {
            return vec2(-1.0);
        }
        span = vec2(t.x, b.x >= 0.0 ? b.x : t.y);
    } else {
        // Going down without meeting the bottom (just below level, the curve falls away): out through the top.
        span = vec2(0.0, dirY > 0.0 ? t.x : (b.x >= 0.0 ? b.x : t.x));
    }
    if (span.y < 0.0 || span.x > 16000.0) {
        return vec2(-1.0);
    }
    return vec2(span.x, min(span.y, 16000.0));
}

// The light of the sun (or the moon) on the clouds. They sit high, where the sunset light has crossed less air than
// the light at the ground: less reddened, and still lit for a while after the sun has left the ground, glowing peach
// over a land already in shade. A rose tint is in it at the golden hour, so they read warmer than the ground's gold.
// above is how many blocks over the cloud base the light lands: the higher, the more of the sun is still above the
// horizon there, so the heads of tall clouds keep the sunset's light longest (alpenglow).
vec3 cloudSunLightAt(float above) {
    // (No higher than 600 blocks' worth: a giant's head thousands of blocks up is not in full daylight at dusk.)
    float h = sunHeight() + min(above, 600.0) * 0.00025;
    vec3 sunLight = vec3(1.0, 0.88, 0.72) * agSunTint * agSunStrength * 2.6 * pow(sunTransmittance(h + 0.04), vec3(0.8));
    sunLight *= mix(vec3(1.0), vec3(1.12, 0.9, 0.95), goldenHour());
    return sunLight * smoothstep(-0.05, 0.02, h) + vec3(0.05, 0.06, 0.09) * agMoonStrength * smoothstep(0.04, 0.16, -sunHeight());
}

vec3 cloudSunLight() {
    return cloudSunLightAt(0.0);
}

// The light of the open sky on the clouds, given precomputed skyAmbient().
vec3 cloudSkyLightWith(vec3 amb) {
    vec3 skyLight = amb * agSkyStrength;
    return mix(skyLight, vec3(dot(skyLight, vec3(0.2126, 0.7152, 0.0722))), 0.25 + 0.6 * goldenHour());
}

// The light of the open sky on the clouds, with most of its blue greyed out: blue under an orange-lit cloud reads as
// purple.
vec3 cloudSkyLight() {
    return cloudSkyLightWith(skyAmbient());
}

// The afterglow: once the sun is below the horizon its last red light still reaches the clouds, from beneath. Their
// bases burn crimson and rose over a land already in dusk, most of all on the sun's side of the sky, and the colour
// deepens as the sun sinks; the same comes before sunrise. It is brief, gone by the time the sun is some four degrees
// down. The Afterglow option (agTwilight.z) sets how strong it is.
vec3 cloudAfterglow(vec3 viewDir) {
    float h = sunHeight();
    float sunSide = max(dot(viewDir, normalize(sunPosition)), 0.0);
    float depth = clamp(-h / 0.12, 0.0, 1.0);
    vec3 afterglow = mix(vec3(1.0, 0.5, 0.36), vec3(0.8, 0.24, 0.26), depth) * agSunTint * agSunStrength;
    float afterglowTime = smoothstep(-0.12, -0.04, h) * (1.0 - smoothstep(-0.01, 0.03, h));
    return afterglow * afterglowTime * agTwilight.z * (0.3 + 0.7 * sunSide * sunSide) * 0.3 * (1.0 - rainStrength);
}

// The light on the shaded bases of clouds with depth, which is what the player mostly sees of them from below:
// for views of the clouds that are not marched (water). Rain greys it as it does the march.
vec3 cloudBaseLightWith(vec3 amb) {
    return cloudSunLight() * 0.3 * (1.0 - 0.7 * rainStrength) + cloudSkyLightWith(amb) * 0.5 * (1.0 - 0.25 * rainStrength);
}

vec3 cloudBaseLight() {
    return cloudBaseLightWith(skyAmbient());
}

// The haze between the eye and a cloud d blocks away, laid over the cloud's premultiplied colour and cover: the same
// air as the land's haze (thinner along the climb to the clouds), so far clouds melt into the sky as far land does,
// without the land's fade at the edge of the loaded world. Cumulus keeps only the thin haze: it fades out over the
// distance its Cumulus Distance option sets (CLOUD_FAR_FADE), so far towers stay in sight as far as that reaches.
vec3 cloudHazeFromSky(vec3 premultiplied, float alpha, vec3 viewDir, float d, vec3 rawSky) {
    float amount = 1.0 - exp(-d * 0.00045 * agFogDensity * (1.0 + 6.0 * rainStrength));
#if CLOUDS != 4
    amount = max(amount, hazeAmount(viewDir * d));
#endif
    return premultiplied * (1.0 - amount) + hazeColorFromSky(viewDir, fogOpen(-1.0), rawSky) * alpha * amount;
}

vec3 cloudHaze(vec3 premultiplied, float alpha, vec3 viewDir, float d) {
    return cloudHazeFromSky(premultiplied, alpha, viewDir, d, skyColor(viewDir));
}
#endif
