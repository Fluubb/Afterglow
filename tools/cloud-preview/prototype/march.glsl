#ifndef CLOUDS_MARCH_GLSL
#define CLOUDS_MARCH_GLSL
#include "/lib/clouds/common.glsl"
// The march through a layer of cloud with depth, for the styles that have it: steps along the ray through the layer,
// gathering the light each bit of cloud sends toward the eye and how much of what lies behind it gets through.
// CLOUD_DENSITY(p, detail, stepSize) is the style's density at a world point, defined before this file is included.
// A style may also define, before including it:
//   CLOUD_HEIGHT_IN(p)   how far up its cloud a point is, 0 at the base and 1 at the top (default: Blocky's layer);
//   CLOUD_STYLE_SIGMA    how much light a block of the thickest cloud takes out (default 0.12);
//   CLOUD_LIGHT_REACH    how far the reads toward the sun reach, as a multiple of Blocky's (default 1);
//   CLOUD_FAR_FADE       fade the clouds out over the last part of the distance CLOUD_FAR, and toward the sky's own
//                        colour further out (none by default);
//   CLOUD_LIGHTNING      add cloudLightning(p), light from flashes inside the clouds;
//   CLOUD_AFTERGLOW_SHADED  the afterglow dims through the cloud on its way from the sun, as sunlight does;
//   CLOUD_SUN_BY_HEIGHT  the sun is seen higher up the cloud, so tall clouds keep the sunset longest;
//   CLOUD_NEAR_CLEAR     no haze over clouds closer than a few hundred blocks, so near clouds stand out crisp;
//   CLOUD_LIGHT_DETAIL_READS  how many of the first reads toward the sun see the cloud's full detail (default 0), so
//                        one lobe shades the next.
#ifndef CLOUD_HEIGHT_IN
#define CLOUD_HEIGHT_IN(p) clamp(((p).y - cloudAltitude()) / cloudDepth(), 0.0, 1.0)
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
        tau += CLOUD_DENSITY(worldPos + toSun * at, detail, at - last) * (at - last);
        last = at;
    }
    return tau * CLOUD_STYLE_SIGMA * (1.0 + 0.5 * rainStrength);
}

// The light a bit of cloud at worldPos (its height above the curved ground in y) sends toward the eye, where it is
// this dense and tau deep (optical depth) from the sun.
vec3 cloudLightThrough(vec3 viewDir, vec3 worldPos, float density, float tau) {
    float v = CLOUD_HEIGHT_IN(worldPos);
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
        // The sky lights the tops more than the bases.
        + cloudSkyLight() * mix(0.35, 1.0, v) * (1.0 - 0.25 * rainStrength)
        // Light bounced up from the sunlit ground.
        + sun * 0.015 * (1.0 - v)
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

// How far along the march a read at u (0 at the start, 1 at the end) lies: steps grow with the distance, so the
// cloud round the eye keeps its cells while far reads spread out.
float marchDistance(float start, float len, float u) {
    float curve = len / max(start + len, 1.0);
    return start + len * mix(u, u * u, curve);
}

// PROTOTYPE. The clouds along a ray: the empty air is crossed by the shape's own distance (never past a cloud), and
// once at a cloud the march goes into it in even steps counted from its surface. No dither: every read is tied to
// the surface, so there are no slices for a dither to hide.
uniform float uMaxIter;
vec4 marchClouds(vec3 viewDir, vec3 dir, vec2 span, float sceneDistance) {
    float end = min(span.y, sceneDistance);
    if (end <= span.x) {
        return vec4(0.0);
    }
    vec3 toSun = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    // Blocks one pixel spans per block of distance.
    float pixel = 2.0 * tan(radians(35.0)) / viewHeight;
    float sigma = CLOUD_STYLE_SIGMA * (1.0 + 0.5 * rainStrength);
    float T = 1.0;
    vec3 color = vec3(0.0);
    float distSum = 0.0;
    float t = span.x;
    int lit = 0;
    vec3 S = vec3(0.0);
    for (int i = 0; i < int(uMaxIter); i++) {
        if (t >= end) {
            break;
        }
        vec3 p = onCurvedSky(cameraPosition + dir * t);
        float exitT, core;
        float sd = blockySD(p, dir, exitT, core);
        // The edge is as soft as a pixel is wide there (at least 0.4 blocks), which is the antialiasing.
        float w = max(0.75 * pixel * t, 0.4);
        if (sd <= -w) {
            t += max(min(-sd - 0.5 * w, exitT), 0.25 * w);
            continue;
        }
        float density = smoothstep(-w, w, sd) * mix(CLOUD_RIM, 1.0, core);
        float ds = min(max(CLOUD_IN_STEP, 2.0 * w), end - t);
        float stepT = exp(-sigma * density * ds);
        if ((lit & 1) == 0) {
            S = cloudLightAt(viewDir, p, toSun, density);
        }
        lit++;
        color += T * S * (1.0 - stepT);
        distSum += t * T * (1.0 - stepT);
        T *= stepT;
        if (T < 0.02) {
            T = 0.0;
            break;
        }
        t += ds;
    }
    float alpha = 1.0 - T;
    if (alpha <= 0.0) {
        return vec4(0.0);
    }
    color /= max(alpha, 1e-4) / alpha;
    float d = distSum / max(alpha, 1e-4);
    vec3 seen = cloudHaze(color * agCloudTint, alpha, viewDir, d);
    return vec4(seen, alpha);
}
#endif
