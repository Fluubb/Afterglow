#ifndef CLOUDS_MARCH_GLSL
#define CLOUDS_MARCH_GLSL
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/march.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.
#include "/lib/clouds/common.glsl"
// The march through a layer of cloud with depth, for the styles that have it: steps along the ray through the layer,
// gathering the light each bit of cloud sends toward the eye and how much of what lies behind it gets through.
// CLOUD_DENSITY(p, detail, stepSize) is the style's density at a world point, defined before this file is included.
// A style may also define, before including it:
//   CLOUD_LIGHT_DENSITY(p, detail, stepSize)  the density the reads toward the sun see (default: CLOUD_DENSITY);
//   CLOUD_HEIGHT_IN(p)   how far up its cloud a point is, 0 at the base and 1 at the top (default: Blocky's layer);
//   CLOUD_STYLE_SIGMA    how much light a block of the thickest cloud takes out (default 0.12);
//   CLOUD_LIGHT_REACH    how far the reads toward the sun reach, as a multiple of Blocky's (default 1);
//   CLOUD_FAR_FADE       fade the clouds out over the last part of the distance CLOUD_FAR, and toward the sky's own
//                        colour further out (none by default);
//   CLOUD_LIGHTNING      add cloudLightning(p), light from flashes inside the clouds;
//   CLOUD_AFTERGLOW_SHADED  the afterglow dims through the cloud on its way from the sun, as sunlight does;
//   CLOUD_SUN_BY_HEIGHT  the sun is seen higher up the cloud, so tall clouds keep the sunset longest;
//   CLOUD_NEAR_CLEAR     no haze over clouds closer than a few hundred blocks, so near clouds stand out crisp;
//   CLOUD_AIR            the air between the eye and the clouds dims them (warming far tops) and fills them with
//                        the sky's own colour, most along rays near level (cloudAir), in place of cloudHaze;
//   CLOUD_LIGHT_DETAIL_READS  how many of the first reads toward the sun see the cloud's full detail (default 0), so
//                        one lobe shades the next;
//   CLOUD_LIGHT_FAR_READS  how many more reads toward the sun go on across the whole cloud (none by default), and
//   CLOUD_LIGHT_FAR_WEIGHT how much the cloud they find dims the light, against cloud close by.
#ifndef CLOUD_LIGHT_DENSITY
#define CLOUD_LIGHT_DENSITY(p, detail, stepSize) CLOUD_DENSITY(p, detail, stepSize)
#endif
#ifndef CLOUD_HEIGHT_IN
#define CLOUD_HEIGHT_IN(p) clamp(((p).y - cloudAltitude()) / cloudDepth(), 0.0, 1.0)
#endif
// CLOUD_SKY_BELOW: how much of the sky lights a cloud's base, against its top's 1 (after CLOUD_HEIGHT_IN, which may set
// what it reads). CLOUD_GROUND_BOUNCE: how much of the sunlight the ground sends back up to it.
#ifndef CLOUD_SKY_BELOW
#define CLOUD_SKY_BELOW 0.35
#endif
#ifndef CLOUD_GROUND_BOUNCE
#define CLOUD_GROUND_BOUNCE 0.015
#endif
// CLOUD_TAU_BELOW: how much of its depth toward the sun dims a cloud's base (1 at the top, whatever it is).
#ifndef CLOUD_TAU_BELOW
#define CLOUD_TAU_BELOW 1.0
#endif
#ifndef CLOUD_STYLE_SIGMA
#define CLOUD_STYLE_SIGMA 0.12
#endif
#ifndef CLOUD_LIGHT_REACH
#define CLOUD_LIGHT_REACH 1.0
#endif

// How finely the clouds are drawn (Cloud Quality): steps through the layer, and reads toward the sun for the light.
#if CLOUD_QUALITY == 1
const int CLOUD_STEPS = 8;
const int CLOUD_LIGHT_READS = 2;
const float CLOUD_DETAIL = 0.0;
#elif CLOUD_QUALITY == 3
const int CLOUD_STEPS = 24;
const int CLOUD_LIGHT_READS = 4;
const float CLOUD_DETAIL = 1.0;
#elif CLOUD_QUALITY == 4
const int CLOUD_STEPS = 40;
const int CLOUD_LIGHT_READS = 6;
const float CLOUD_DETAIL = 1.0;
#else
const int CLOUD_STEPS = 16;
const int CLOUD_LIGHT_READS = 3;
const float CLOUD_DETAIL = 1.0;
#endif

// The pixel the march is for: the fragment's own, unless the program including this defines another first (a compute
// program has no fragment; deferred1_a marches a different pixel of each block every frame).
#ifndef CLOUD_PIXEL
#define CLOUD_PIXEL ivec2(gl_FragCoord.xy)
#endif

#ifdef CLOUD_MARCHER
// How far away the clouds the march found are, in blocks, each bit weighted by how much of it shows; 1e6 when it found
// none. Kept with the march's colour for the history (lib/clouds/temporal.glsl).
float cloudMarchDistance = 1e6;
#endif

// Blue noise (noisetex's alpha, a 64-texel tile), moved on every frame by the golden ratio so the history and TAAU
// blend the march's steps together into fine grain, not slices.
float cloudDither(ivec2 pixel) {
    float n = texelFetch(noisetex, pixel & 63, 0).a;
    return fract(n + mod(float(frameCounter), 1024.0) * 0.618034);
}

float cloudDither() {
    return cloudDither(CLOUD_PIXEL);
}

// How much cloud lies between a point and the sun, as optical depth: reads at growing distances toward it.
float cloudDepthToSun(vec3 worldPos, vec3 toSun) {
    const float AT[6] = float[6](1.5, 4.0, 9.0, 18.0, 30.0, 45.0);
    float tau = 0.0;
    float last = 0.0;
    for (int i = 0; i < CLOUD_LIGHT_READS; i++) {
        float at = AT[i] * CLOUD_LIGHT_REACH;
#ifdef CLOUD_LIGHT_DETAIL_READS
        float detail = i < CLOUD_LIGHT_DETAIL_READS ? CLOUD_DETAIL : 0.0;
#else
        float detail = 0.0;
#endif
        tau += CLOUD_LIGHT_DENSITY(worldPos + toSun * at, detail, at - last) * (at - last);
        last = at;
    }
#ifdef CLOUD_LIGHT_FAR_READS
    // And on across the whole cloud, for clouds far wider than those reads reach: a few more, each over twice as far
    // as the last, seeing only the cloud's broad mass. Without them a giant's far side and base are lit wherever
    // the near reads happen to come out into a hollow. Light finds its way round and through so much cloud by many
    // bounces, so this far mass dims it less, block for block, than the cloud close by (CLOUD_LIGHT_FAR_WEIGHT).
    float mass = 0.0;
    for (int i = 0; i < CLOUD_LIGHT_FAR_READS; i++) {
        float at = last * 2.2;
        mass += CLOUD_LIGHT_DENSITY(worldPos + toSun * at, 0.0, at - last) * (at - last);
        last = at;
    }
    tau += mass * CLOUD_LIGHT_FAR_WEIGHT;
#ifdef CUMULUS_DEEP_SHADE
    // And beyond those, the giants the cluster map says stand in the way: a bank shades the bank behind it.
    tau += cumulusMassToSun(worldPos, toSun, last) * CLOUD_LIGHT_FAR_WEIGHT * 0.5;
#endif
#endif
    return tau * CLOUD_STYLE_SIGMA * (1.0 + 0.5 * rainStrength);
}

// The light a bit of cloud at worldPos (its height above the curved ground in y) sends toward the eye, where it is
// this dense and tau deep (optical depth) from the sun.
vec3 cloudLightThrough(vec3 viewDir, vec3 worldPos, float density, float tau) {
    float v = CLOUD_HEIGHT_IN(worldPos);
    tau *= mix(CLOUD_TAU_BELOW, 1.0, v);
    float c = dot(viewDir, normalize(shadowLightPosition));
    // Light that has bounced inside the cloud: three ever weaker, ever wider rounds (an approximation of the light
    // scattered many times), each scattered mostly onward (silver edges toward the sun) and a little back.
    float energy = 0.0;
    for (int o = 0; o < 3; o++) {
        float k = pow(0.38, float(o));
        // Against light scattered evenly (1), so the edges toward the sun glow without blowing out.
        float phase = mix(scatterPhase(c, 0.6 * k), scatterPhase(c, -0.3 * k), 0.3) * 12.566;
        energy += k * exp(-tau * pow(0.6, float(o))) * phase;
    }
    // Dark just inside the sunlit edges, as real cumulus is (the powder effect).
    float powder = 1.0 - exp(-2.0 * density * 6.0);
#ifdef CLOUD_SUN_BY_HEIGHT
    vec3 sun = cloudSunLightAt(max(worldPos.y - cloudAltitude(), 0.0)) * (1.0 - 0.7 * rainStrength);
#else
    vec3 sun = cloudSunLight() * (1.0 - 0.7 * rainStrength);
#endif
    return sun * energy * mix(1.0, powder, 0.6 * smoothstep(0.0, 0.6, tau)) * 0.9
        // The sky lights the tops more than the bases, and the underside of a giant least: so much cloud stands
        // round it that little of the sky is seen from there.
        // (Cumulus: lighter under small clouds, darkest under a giant, cumulusSkyBelow.)
        + cloudSkyLight() * mix(CLOUD_SKY_BELOW, 1.0, v) * (1.0 - 0.25 * rainStrength)
        // Light bounced up from the sunlit ground.
        + sun * CLOUD_GROUND_BOUNCE * (1.0 - v)
        // The afterglow burns on the bases.
#ifdef CLOUD_AFTERGLOW_SHADED
        // The afterglow comes from the sun's side too: it reaches what faces it, not the heart of a big cloud.
        + cloudAfterglow(viewDir) * (1.0 - v) * (1.0 - v) * 1.2 * (exp(-tau * 0.6) + 0.12)
#else
        + cloudAfterglow(viewDir) * (1.0 - v) * (1.0 - v) * 1.2
#endif
#ifdef CLOUD_LIGHTNING
        + cloudLightning(worldPos)
#endif
        ;
}

// The light a bit of cloud at worldPos sends toward the eye, where it is this dense: the cloud toward the sun read.
vec3 cloudLightAt(vec3 viewDir, vec3 worldPos, vec3 toSun, float density) {
    return cloudLightThrough(viewDir, worldPos, density, cloudDepthToSun(worldPos, toSun));
}

#ifdef CLOUD_AIR
// The air between the eye and a cloud d blocks away along dir (world; viewDir in view space), laid over the cloud's
// premultiplied colour and cover (CLOUD_AIR), in place of cloudHaze. The air takes some of the cloud's light out on
// the way, blue more than red, so far sunlit tops dim only a little and turn from white to cream; and it adds light
// of its own, the colour of the sky behind the cloud, so the shaded sides fill with sky first and melt into it while
// the tops still stand out. The air is thickest low down: a ray that runs near level passes through far more of it
// than one that climbs, so a far cloud's base is taken long before its head. From high above the clouds the air is
// thin, and the low air counts for less. Where there is a far surface (lib/horizon.glsl) for the bases to end on,
// the low air is deeper still: a far giant's lowest part is nearly the horizon's colour, where without the surface
// so much air would only make the whole cloud a pale ghost against open sky. The rate along climbing rays is the
// same either way, so the crowns keep their light.
vec3 cloudAir(vec3 premultiplied, float alpha, vec3 viewDir, vec3 dir, float d) {
#ifdef HORIZON
    float low = 1.0 + 5.0 * exp(-abs(dir.y) * 20.0) * exp(-max(cameraPosition.y - cloudAltitude(), 0.0) / 600.0);
#else
    float low = 1.0 + 2.0 * exp(-abs(dir.y) * 20.0) * exp(-max(cameraPosition.y - cloudAltitude(), 0.0) / 600.0);
#endif
    vec3 taken = 1.0 - exp(-d * 0.0003 * agFogDensity * (1.0 + 6.0 * rainStrength) * low * vec3(0.7, 0.9, 1.25));
    // In rain the air is the haze's own grey, as for the other styles.
    vec3 air = mix(skyColor(viewDir) * agSkyStrength, hazeColorTo(viewDir), rainStrength);
#ifdef HORIZON
    // Below level the air behind a cloud ends on the far surface: its colour there, so a base meets it unseen.
    if (dir.y < 0.0) {
        air = horizonColor(viewDir, dir, air);
    }
#endif
    return premultiplied * (1.0 - taken) + air * alpha * taken;
}
#endif

// How far along the march a read at u (0 at the start, 1 at the end) lies: steps grow with the distance, so the
// cloud round the eye keeps its cells while far reads spread out.
float marchDistance(float start, float len, float u) {
    float curve = len / max(start + len, 1.0);
    return start + len * mix(u, u * u, curve);
}

#ifdef CLOUD_ADAPTIVE
// One stretch of the march, with steps that follow the clouds (CLOUD_ADAPTIVE): the clouds along a ray between the
// distances in span, short of end, gathered into the light so far (color), how much still gets through (T) and the
// distances' sum (distSum), front to back. Where there is cloud the reads are a fine stride apart: about what a pixel
// spans there, and never less than 6 blocks, so the style draws every part of its shape a pixel can show, at any
// distance. Through clear air the stride grows, up to four fine steps where a cloud could still be met, and far
// further where the style says none can be (CLOUD_EMPTY); a read that finds cloud, or air that could hold it, after
// such a stride goes back and comes on again finely, so no edge is met mid-stride. Which pixels a stride lands in
// changes with the dither every frame, and the history blends them.
void marchSpan(vec3 viewDir, vec3 dir, vec3 toSun, vec2 span, float end, float jitter, inout float T, inout vec3 color,
               inout float distSum) {
    end = min(span.y, end);
    if (span.x < 0.0 || end <= span.x || T < 0.02) {
        return;
    }
    // What one pixel spans a block away, and half as much again.
    float pixel = 3.0 / (gbufferProjection[1][1] * viewHeight);
    int budget = 5 * CLOUD_STEPS;
    float t = span.x;
    // Leaps are not taken again before here: where the last one was called back from.
    float guard = -1.0;
    float stride = max(6.0, t * pixel);
    t += stride * jitter;
    for (int i = 0; i < budget && t < end; i++) {
        // The fine stride here; wider as the reads run out, so a long path is still marched to its end.
        float fine = max(6.0, t * pixel) * (1.0 + 5.0 * smoothstep(0.5, 1.0, float(i) / float(budget)));
        vec3 p = onCurvedSky(cameraPosition + dir * t);
#ifdef CLOUD_EMPTY
        if (CLOUD_EMPTY(p)) {
            stride = t < guard ? min(max(stride, fine) * 1.4, 4.0 * fine) : min(max(stride, fine) * 2.0, 600.0);
            t += stride;
            continue;
        }
        if (stride > 4.5 * fine) {
            // Out of the clear air in one long stride: back to where it began, and on at a pace that meets no
            // cloud mid-stride.
            guard = t;
            t -= stride;
            stride = 4.0 * fine;
            t += stride;
            continue;
        }
#endif
        float density = CLOUD_DENSITY(p, CLOUD_DETAIL, fine);
        if (density <= 0.0) {
            stride = min(max(stride, fine) * 1.4, 4.0 * fine);
            t += stride;
            continue;
        }
        if (stride > 1.5 * fine) {
            // Into a cloud in one stride: back, and in finely, so its edge is found to a fine stride.
            t -= stride;
            stride = fine;
            t += stride * (0.5 + 0.5 * jitter);
            continue;
        }
        float stepT = exp(-CLOUD_STYLE_SIGMA * (1.0 + 0.5 * rainStrength) * density * stride);
        vec3 S = cloudLightAt(viewDir, p, toSun, density);
        color += T * S * (1.0 - stepT);
        distSum += t * T * (1.0 - stepT);
        T *= stepT;
        if (T < 0.02) {
            break;
        }
        stride = fine;
        t += stride;
    }
}
#else
// One stretch of the march: the clouds along a ray between the distances in span, short of end, gathered into the
// light so far (color), how much still gets through (T) and the distances' sum (distSum), front to back.
void marchSpan(vec3 viewDir, vec3 dir, vec3 toSun, vec2 span, float end, float jitter, inout float T, inout vec3 color,
               inout float distSum) {
    end = min(span.y, end);
    if (span.x < 0.0 || end <= span.x || T < 0.02) {
        return;
    }
    // Long paths through the layer (rays that graze it) get more steps, up to twice the level's.
    int n = int(min(2.0 * float(CLOUD_STEPS), max(float(CLOUD_STEPS), (end - span.x) / 24.0)));
    float len = end - span.x;
    float curve = len / max(span.x + len, 1.0);
    for (int i = 0; i < n; i++) {
        float u = (float(i) + jitter) / float(n);
        float t = marchDistance(span.x, len, u);
        // This read's share of the path: the spacing of the reads round it.
        float ds = len * mix(1.0, 2.0 * max(u, 0.5 / float(n)), curve) / float(n);
        vec3 p = onCurvedSky(cameraPosition + dir * t);
        float density = CLOUD_DENSITY(p, CLOUD_DETAIL, ds);
        if (density > 0.0) {
            float stepT = exp(-CLOUD_STYLE_SIGMA * (1.0 + 0.5 * rainStrength) * density * ds);
            vec3 S = cloudLightAt(viewDir, p, toSun, density);
            color += T * S * (1.0 - stepT);
            distSum += t * T * (1.0 - stepT);
            T *= stepT;
            if (T < 0.02) {
                break;
            }
        }
    }
}

#endif

// The clouds along a ray (view direction viewDir, world direction dir) between the distances in span and then those
// in after (a second stretch further along the ray, or one with x below 0 for none), short of sceneDistance:
// premultiplied colour with the haze laid over it, and cover in alpha.
vec4 marchClouds(vec3 viewDir, vec3 dir, vec2 span, vec2 after, float sceneDistance) {
    float jitter = cloudDither();
    vec3 toSun = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    float T = 1.0;
    vec3 color = vec3(0.0);
    float distSum = 0.0;
    marchSpan(viewDir, dir, toSun, span, sceneDistance, jitter, T, color, distSum);
    marchSpan(viewDir, dir, toSun, after, sceneDistance, jitter, T, color, distSum);
    float alpha = 1.0 - T;
    if (alpha <= 0.0) {
        return vec4(0.0);
    }
    float d = distSum / max(alpha, 1e-4);
#ifdef CLOUD_MARCHER
    cloudMarchDistance = d;
#endif
#ifdef CLOUD_FAR_FADE
    // Thinned away over the last part of the distance they are drawn to, so they end in the haze, not at a ring.
    float keep = 1.0 - smoothstep(0.85 * CLOUD_FAR, CLOUD_FAR, d);
    color *= keep;
    alpha *= keep;
    if (alpha <= 0.0) {
        return vec4(0.0);
    }
#endif
#ifdef CLOUD_AIR
    vec3 seen = cloudAir(color * agCloudTint, alpha, viewDir, dir, d);
#else
    vec3 seen = cloudHaze(color * agCloudTint, alpha, viewDir, d);
#endif
#ifdef CLOUD_NEAR_CLEAR
    seen = mix(color * agCloudTint, seen, smoothstep(150.0, 600.0, d));
#endif
#if defined CLOUD_FAR_FADE && !defined CLOUD_AIR
    // Far clouds take on a little of the colour of the sky behind them, so the horizon reads as deep air. Only a
    // little, and only over the far half: the clouds that form far off are the ones meant to be seen, and the thin
    // haze above has already softened them.
    seen = mix(seen, skyColor(viewDir) * agSkyStrength * alpha, 0.35 * smoothstep(0.5 * CLOUD_FAR, CLOUD_FAR, d));
#endif
    return vec4(seen, alpha);
}

// The clouds along a ray between the distances in span alone.
vec4 marchClouds(vec3 viewDir, vec3 dir, vec2 span, float sceneDistance) {
    return marchClouds(viewDir, dir, span, vec2(-1.0), sceneDistance);
}
#endif
