#ifndef CLOUDS_BLOCKYMARCH_GLSL
#define CLOUDS_BLOCKYMARCH_GLSL
#include "/lib/clouds/blocky.glsl"
#include "/lib/clouds/march.glsl"
// The march through Blocky clouds. They are drawn as solid shapes of soft air more than as a volume: the empty air is
// crossed by the shape's own distance, never past a cloud, and once at a cloud the march goes into it in even steps
// counted from its surface. Every read is tied to the surface, so there are no slices for a dither to hide and a
// single frame is clean. Each face is lit in one clear tone, so the shapes read from below.

// How finely they are drawn (Cloud Quality): the most reads along a ray, how far apart the reads inside a cloud are
// (in blocks), and how many of those reads share one read of the light.
#if CLOUD_QUALITY == 1
const int BLOCKY_READS = 40;
const float BLOCKY_IN_STEP = 3.5;
const int BLOCKY_LIGHT_EVERY = 2;
#elif CLOUD_QUALITY == 3
const int BLOCKY_READS = 96;
const float BLOCKY_IN_STEP = 2.0;
const int BLOCKY_LIGHT_EVERY = 1;
#elif CLOUD_QUALITY == 4
const int BLOCKY_READS = 128;
const float BLOCKY_IN_STEP = 1.5;
const int BLOCKY_LIGHT_EVERY = 1;
#else
const int BLOCKY_READS = 64;
const float BLOCKY_IN_STEP = 2.5;
const int BLOCKY_LIGHT_EVERY = 2;
#endif

// How far out Blocky clouds are drawn, in blocks: they thin away into the sky before it.
const float BLOCKY_FAR = 4000.0;

// The light a bit of Blocky cloud sends toward the eye. The base is evenly shaded and the tone climbs the sides to a
// bright top, so the rounded rim outlines each cloud from below; the cloud toward the sun dims it gently (softened
// reads, so the base is not blotched); thin edges seen toward the sun glow a little, as real cloud does. What is in shade takes
// its colour from the sky behind the cloud (sky), a little lighter and nearer the cloud's own light than it, so the
// shaded bases and sides sit in the sky instead of standing grey against it. distant (0..1) is how far into the
// distance fog the cloud is: there the reads toward the sun are left out.
vec3 blockyLightPrecomputed(vec3 worldPos, vec3 toSun, float distant, float fwdGlow, vec3 sun, vec3 skyAmbientCol,
        vec3 sky, vec3 afterglowCol) {
    float v = CLOUD_HEIGHT_IN(worldPos);
    float form = mix(0.18, 1.0, pow(v, 0.8));
    float open = 0.75;
    if (distant < 1.0) {
        open = mix(exp(-0.45 * cloudDepthToSun(worldPos, toSun)), open, distant);
    }
    float s = form * mix(0.4, 1.0, open) + open * fwdGlow;
    vec3 lit = sun * (0.07 + 0.42 * s)
        // The sky lights the tops more than the bases.
        + skyAmbientCol * mix(0.75, 1.15, v);
    // Once the sun is down the sky is brighter than the light left on the cloud: the cloud's light is then no less
    // than the sky's in any colour, or the cloud would be a dark shape with a darker rim against the dusk.
    lit = max(lit, sky * 1.12);
    // The shade: the sky's own colour, lifted a little toward the cloud's light so the cloud still stands out of it.
    vec3 shade = mix(sky, lit, 0.35) * 1.12;
    return mix(shade, lit, smoothstep(0.1, 0.75, s))
        // The afterglow burns most on the bases, on what faces the sun; the rim keeps some, so it is not left dark.
        + afterglowCol * mix(1.0, 0.45, v) * (0.4 + 0.6 * open);
}

vec3 blockyLight(vec3 viewDir, vec3 worldPos, vec3 toSun, float distant, vec3 sky) {
    float c = max(dot(viewDir, normalize(shadowLightPosition)), 0.0);
    float fwdGlow = 0.25 * c * c * c * c;
    vec3 sun = cloudSunLight() * (1.0 - 0.7 * rainStrength);
    vec3 skyAmbientCol = cloudSkyLight() * (1.0 - 0.25 * rainStrength);
    vec3 afterglowCol = cloudAfterglow(viewDir) * 1.2;
    return blockyLightPrecomputed(worldPos, toSun, distant, fwdGlow, sun, skyAmbientCol, sky, afterglowCol);
}

// The Blocky clouds along a ray (view direction viewDir, world direction dir) between the distances in span, short
// of sceneDistance: premultiplied colour with the haze and the fog laid over it, and cover in alpha.
vec4 marchBlocky(vec3 viewDir, vec3 dir, vec2 span, float sceneDistance) {
    float end = min(min(span.y, sceneDistance), BLOCKY_FAR);
    if (end <= span.x) {
        return vec4(0.0);
    }
    vec3 toSun = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    vec3 sky = skyColor(viewDir) * agSkyStrength;
    float c = max(dot(viewDir, normalize(shadowLightPosition)), 0.0);
    float fwdGlow = 0.25 * c * c * c * c;
    vec3 sun = cloudSunLight() * (1.0 - 0.7 * rainStrength);
    vec3 skyAmbientCol = cloudSkyLight() * (1.0 - 0.25 * rainStrength);
    vec3 afterglowCol = cloudAfterglow(viewDir) * 1.2;
    // How many blocks one pixel spans, per block of distance.
    float pixel = 2.0 / viewHeight / gbufferProjection[1][1];
    float sigma = CLOUD_STYLE_SIGMA * (1.0 + 0.5 * rainStrength);
    float T = 1.0;
    vec3 color = vec3(0.0);
    float distSum = 0.0;
    float t = span.x;
    int lit = 0;
    vec3 S = vec3(0.0);
    bool spent = true;
    for (int i = 0; i < BLOCKY_READS; i++) {
        if (t >= end) {
            spent = false;
            break;
        }
        vec3 p = onCurvedSky(cameraPosition + dir * t);
        float exitT;
        float sd = blockyShape(p, dir, exitT);
        // The edge is as soft as a pixel is wide there (at least 0.4 blocks), which smooths it without a dither.
        float w = max(0.75 * pixel * t, 0.4);
        if (sd <= -w) {
            t += max(min(-sd - 0.5 * w, exitT), 0.25 * w);
            continue;
        }
        float density = smoothstep(-w, w, sd);
        // Wider steps farther off, where the fog hides them.
        float ds = min(max(BLOCKY_IN_STEP * (1.0 + t / 600.0), 2.0 * w), end - t);
        float stepT = exp(-sigma * density * ds);
        if (lit % BLOCKY_LIGHT_EVERY == 0) {
            S = blockyLightPrecomputed(p, toSun, smoothstep(400.0, 1000.0, t), fwdGlow, sun, skyAmbientCol, sky,
                afterglowCol);
        }
        lit++;
        color += T * S * (1.0 - stepT);
        distSum += t * T * (1.0 - stepT);
        T *= stepT;
        if (T < 0.02) {
            T = 0.0;
            spent = false;
            break;
        }
        t += ds;
    }
    if (spent) {
        // A ray that grazes the layer so long that its reads ran out: what is left of it sees how much of the sky
        // the cells cover along it (four smooth reads), not single cells, which that far off are a pixel or two.
        float rest = min(end - t, 1500.0);
        float share = 0.0;
        for (int k = 0; k < 4; k++) {
            share += 0.25 * blockyShare(cameraPosition.xz + dir.xz * (t + rest * (float(k) + 0.5) / 4.0));
        }
        vec3 p = cameraPosition + dir * t;
        float stepT = exp(-sigma * share * rest);
        color += T * blockyLight(viewDir, vec3(p.x, cloudAltitude() + 0.5 * cloudDepth(), p.z), toSun, 1.0, sky) * (1.0 - stepT);
        distSum += t * T * (1.0 - stepT);
        T *= stepT;
    }
    float alpha = 1.0 - T;
    if (alpha <= 0.0) {
        return vec4(0.0);
    }
    float d = distSum / max(alpha, 1e-4);
    // Thinned away toward the distance they are drawn to, so they end in the sky, not at a ring or a jagged horizon.
    float keep = 1.0 - smoothstep(0.45 * BLOCKY_FAR, BLOCKY_FAR, d);
    color *= keep;
    alpha *= keep;
    vec3 seen = cloudHaze(color * agCloudTint, alpha, viewDir, d);
    // A subtle fog of the sky's own colour on top of the land's haze: thin on the clouds overhead, deep far off.
    seen = mix(seen, sky * alpha, 0.5 * (1.0 - exp(-d / 2000.0)));
    return vec4(seen, alpha);
}
#endif
