#ifndef CLOUDS_CUMULUS_GLSL
#define CLOUDS_CUMULUS_GLSL
#include "/lib/clouds/common.glsl"
// Cumulus clouds: small fair-weather puffs, and here and there great towers rising a hundred blocks and more, their
// heads rounded and their edges worn into billows. Where the towers grow is fixed in the world by a slow noise, so
// the horizon fills with them while the sky overhead is mostly puffs; a tower flown toward stays a tower. The shapes
// boil slowly as they drift (Turbulence), faster in rain and thunder.

// How far out Cumulus clouds are drawn, in blocks (Cumulus Distance).
const float CUMULUS_FAR = float(CUMULUS_DISTANCE);

// The width of a puff's billows, in blocks (the noise's largest cell), scaled by Cumulus Size (agCumulus.x); the
// towers' are four times as wide.
float cumulusFeature() {
    return 48.0 * agCumulus.x;
}

// Time for the shapes' boiling: game seconds sped up by Turbulence (agCumulus.w), and more in rain and thunder.
float cumulusTime() {
    return cloudTime() * agCumulus.w * (1.0 + rainStrength + 2.0 * thunderStrength);
}

// The slow noise the whole cloud field follows at a point (wind included): x how much it grows towers, y a broad
// swing in how cloudy the sky is, so the clouds gather in some parts of the sky and thin in others.
vec2 cumulusField(vec2 xz) {
    vec4 n = texture2D(noisetex, (xz + cloudWind()) / (32000.0 * agCumulus.x));
    // Tower Amount (agCumulus.y) moves where the towers start: 0 none, 1 about a third of the world, 2 nearly all.
    float t = 1.0 - 0.45 * agCumulus.y;
    return vec2(smoothstep(t - 0.12, t + 0.12, n.r), n.g - 0.5);
}

float cumulusTowers(vec2 xz) {
    return cumulusField(xz).x;
}

// The local cloud top above the base, in blocks: puffs 25 deep (Cloud Thickness, agClouds.w), towers up to 150
// (Tower Height, agCumulus.z), half as tall again in a thunderstorm.
float cumulusTop(float towers) {
    return mix(25.0 * agClouds.w, 150.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength), towers);
}

// The top of the tallest tower there can be, for the layer the march goes through.
float cumulusLayerTop() {
    return cloudAltitude() + max(25.0 * agClouds.w, 150.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength));
}

// How far up its own cloud a point is: 0 at the base, 1 at the local top.
float cumulusHeightIn(vec3 worldPos) {
    return clamp((worldPos.y - cloudAltitude()) / cumulusTop(cumulusTowers(worldPos.xz)), 0.0, 1.0);
}

// The noise volume, from the pack's 2D noise: c is in units of the billows' cell (32 to a tile of noisetex). The
// height is read as slices of the texture, each moved across it, mixed between the two nearest (as Complementary
// Reimagined does). One slice step is a quarter of a cell. x: the billows (value noise); y, z, w: the wear, inverted
// cellular noise at two, four and eight times the billows' frequency (w is finer value noise here).
vec4 cumulusNoise2D(vec3 c) {
    float z = c.y * 4.0;
    float iz = floor(z);
    float fz = z - iz;
    vec2 a = vec2(23.0, 29.0) * mod(iz, 128.0) / 256.0;
    vec2 b = vec2(23.0, 29.0) * mod(iz + 1.0, 128.0) / 256.0;
    vec2 uv = c.xz / 32.0;
    vec4 n = mix(texture2D(noisetex, uv + a), texture2D(noisetex, uv + b), fz);
    vec2 wa = uv * 4.0 + a;
    vec2 wb = uv * 4.0 + b;
    float w1 = mix(texture2D(noisetex, wa).b, texture2D(noisetex, wb).b, fz);
    float w2 = mix(texture2D(noisetex, wa * 2.0 + 0.37).b, texture2D(noisetex, wb * 2.0 + 0.37).b, fz);
    return vec4(n.r, w1, w2, n.g);
}

// The billows alone, for the light's reads toward the sun and wide steps.
float cumulusBase(vec3 c) {
    float z = c.y * 4.0;
    float iz = floor(z);
    vec2 uv = c.xz / 32.0;
    return mix(texture2D(noisetex, uv + vec2(23.0, 29.0) * mod(iz, 128.0) / 256.0).r,
               texture2D(noisetex, uv + vec2(23.0, 29.0) * mod(iz + 1.0, 128.0) / 256.0).r, z - iz);
}

vec4 cumulusNoise(vec3 c) {
    return cumulusNoise2D(c);
}

// How much cloud there is at a point of the world: 0 in clear air, 1 deep in a cloud. detail (0..1) wears the edges
// into billows. stepSize is how far apart the reads round this one are, in blocks: noise finer than that would be
// hit or missed from one read to the next (bands when turning), so each part of the shape gives way to its average
// as the reads spread past it, the wear first, then the puffs, then the towers.
float cumulusDensity(vec3 worldPos, float detail, float stepSize) {
    vec2 field = cumulusField(worldPos.xz);
    float towers = field.x;
    float h = (worldPos.y - cloudAltitude()) / cumulusTop(towers);
    if (h < 0.0 || h > 1.0) {
        return 0.0;
    }
    // Flat bases, heads drawn in toward the top: only the densest billows reach it, so the tops come out rounded.
    float profile = smoothstep(0.0, 0.08, h) * (1.0 - smoothstep(0.45, 1.0, h));
    // Cloud Coverage (agAirMix.y), rain and thunder fill the sky; towers stand in cloudier air.
    float cover = clamp(0.42 + (agAirMix.y - 1.0) * 0.2 + 0.25 * rainStrength + 0.15 * thunderStrength
        + 0.08 * towers + 0.3 * field.y, 0.02, 0.95);
    float threshold = 1.0 - cover + 0.3 * (1.0 - profile);

    float feature = cumulusFeature();
    vec3 p = worldPos + vec3(cloudWind().x, 0.0, cloudWind().y);
    // A slow warp that changes with the boiling, so the shapes do not only slide.
    vec2 warp = texture2D(noisetex, p.xz / 2048.0 + cumulusTime() * 0.0004).rg - 0.5;
    p.xz += warp * 30.0;
    float puffFade = smoothstep(0.25, 0.5, stepSize / feature);
    float towerFade = smoothstep(0.25, 0.5, stepSize / (4.0 * feature));
    float base = 0.0;
    if (towers < 0.999) {
        base += mix(cumulusBase(p / feature), 0.5, puffFade) * (1.0 - towers);
    }
    if (towers > 0.001) {
        base += mix(cumulusBase(p / (4.0 * feature)), 0.5, towerFade) * towers;
    }
    // Reads further apart than the billows see the share of the sky they cover, not single billows.
    float spread = 0.06 + 0.15 * mix(puffFade, towerFade, towers);
    float density = smoothstep(threshold - spread, threshold + spread, base);
    if (density <= 0.0 || detail <= 0.0) {
        return density;
    }
    // Wear: the edges eaten into billows, more toward the base (wispy undersides) than at the head. It rises through
    // the cloud with the boiling. Each octave gives way when the reads spread past half its size.
    vec3 q = (p + vec3(0.0, 0.6, 0.0) * cumulusTime()) / feature;
    vec4 n = cumulusNoise(q);
    float w = (1.0 - n.y) * 0.6 * (1.0 - smoothstep(0.12, 0.25, stepSize / feature))
            + (1.0 - n.z) * 0.4 * (1.0 - smoothstep(0.06, 0.12, stepSize / feature));
    float wear = w * 0.35 * detail * mix(1.0, 0.6, h);
    return clamp((density - wear) / (1.0 - wear), 0.0, 1.0);
}
#endif
