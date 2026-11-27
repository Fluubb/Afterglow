#ifndef CLOUDS_CUMULUS_GLSL
#define CLOUDS_CUMULUS_GLSL
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/cumulus.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/ground.glsl"
// Cumulus clouds: small fair-weather puffs, and here and there great towers rising a hundred blocks and more, their
// heads rounded and their edges worn into billows. Where the towers grow is fixed in the world by a slow noise, so
// the horizon fills with them while the sky overhead is mostly puffs; a tower flown toward stays a tower. The shapes
// boil slowly as they drift (Turbulence), faster in rain and thunder.

// How far out Cumulus clouds are drawn, in blocks (Cumulus Distance).
const float CUMULUS_FAR = float(CUMULUS_DISTANCE);

// How many sizes of billows grow on the billows' edges (Cloud Quality), each half the one before. They all come from
// one more read of the noise volume per step, which Medium cannot afford within its budget: from High up only.
#if CLOUD_QUALITY <= 2
const int CUMULUS_BILLOW_OCTAVES = 0;
#else
const int CUMULUS_BILLOW_OCTAVES = 3;
#endif

// The width of a puff's billows, in blocks (the noise's largest cell), scaled by Cumulus Size (agCumulus.x): the unit
// of the clouds' outlines. The towers' columns are four times as wide.
float cumulusBody() {
    return 144.0 * agCumulus.x;
}

// The unit of the detail on the outlines, in blocks (the bumps' and the wear's cell), scaled by Cumulus Size: finer
// than the body, so wide clouds still have small billows on their edges.
float cumulusGrain() {
    return 80.0 * agCumulus.x;
}

// Time for the shapes' boiling: game seconds sped up by Turbulence (agCumulus.w), and more in rain and thunder.
float cumulusTime() {
    return cloudTime() * agCumulus.w * (1.0 + rainStrength + 2.0 * thunderStrength);
}

// The slow noise the whole cloud field follows at a point (wind included): x how much it grows towers, y a broad
// swing in how cloudy the sky is, so the clouds gather in some parts of the sky and thin in others, z which region of
// the noise volume the shapes there are read from (cumulusRegion).
vec3 cumulusField(vec2 xz) {
    vec4 n = texture2D(noisetex, (xz + cloudWind()) / (32000.0 * agCumulus.x));
    // Tower Amount (agCumulus.y) moves where the towers start: 0 none, 1 about a third of the world, 2 nearly all.
    float t = 1.0 - 0.45 * agCumulus.y;
    return vec3(smoothstep(t - 0.12, t + 0.12, n.r), n.g - 0.5, n.b);
}

// Mountain weather, where the camera is in a mountain biome (agMountainRange; the low cloud itself, agMountain): low cloud lies on the slopes from the evening
// through the night and the dawn, and burns off over the morning, as valley and slope cloud does once the sun warms
// the ground; by the afternoon the same warmth builds Cumulus over the peaks instead. Each day brings its own amount
// and its own level for the low cloud. A day here runs from noon to noon, when the low cloud is gone, so a new day's
// never shows arriving.
float mountainDayHash(float salt) {
    float day = float(worldDay) + (worldTime >= 6000 ? 1.0 : 0.0);
    return fract(sin(day * 91.345 + salt) * 47453.5453);
}

// How much low cloud the time of day and the day allow: 1 through the night and at dawn, gone by late morning, back
// in part by the evening. Each day brings its own amount, from about half to full; more while the ground is wet.
float mountainMorning() {
    float t = float(worldTime);
    float hour = t < 11000.0 ? 1.0 - smoothstep(1000.0, 4500.0, t)
                             : 0.6 * smoothstep(11000.0, 14000.0, t) + 0.4 * smoothstep(15000.0, 19000.0, t);
    float day = 0.45 + 0.55 * mountainDayHash(0.0);
    return hour * clamp(day + 0.6 * wetness, 0.0, 1.0);
}

// How far the afternoon's building has gone: from early afternoon to the late afternoon.
float mountainAfternoon() {
    float t = float(worldTime);
    return smoothstep(5000.0, 8000.0, t) * (1.0 - smoothstep(10500.0, 12500.0, t));
}

// How much a point grows towers: the field's, and more over the mountains in the afternoon (as cumulusDensity has it).
float cumulusTowers(vec2 xz) {
    return clamp(cumulusField(xz).x + 0.35 * clamp(agMountainRange, 0.0, 1.0) * mountainAfternoon(), 0.0, 1.0);
}

// The local cloud top above the base, in blocks: puffs 56 deep (Cloud Thickness, agClouds.w), towers up to 190
// (Tower Height, agCumulus.z), half as tall again in a thunderstorm. A noise a few clouds wide, drifting with them,
// raises or lowers it by up to 15% (vary, that noise's read: cumulusTopVary), so neighbouring clouds don't share one
// ceiling.
float cumulusTopVary(vec2 xz) {
    return texture2D(noisetex, (xz + cloudWind()) / (2250.0 * agCumulus.x)).g;
}

float cumulusTopFrom(float towers, float vary) {
    float top = mix(56.0 * agClouds.w, 190.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength), towers);
    return top * (1.0 + 0.3 * (clamp(vary, 0.0, 1.0) - 0.5));
}

float cumulusTop(float towers, vec2 xz) {
    return cumulusTopFrom(towers, cumulusTopVary(xz));
}

// The top of the tallest tower there can be, for the layer the march goes through (the most cumulusTop raises it).
float cumulusLayerTop() {
    return cloudAltitude() + 1.15 * max(56.0 * agClouds.w, 190.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength));
}

// How far up its own cloud a point is: 0 at the base, 1 at the local top.
float cumulusHeightIn(vec3 worldPos) {
    return clamp((worldPos.y - cloudAltitude()) / cumulusTop(cumulusTowers(worldPos.xz), worldPos.xz), 0.0, 1.0);
}

// The region of the noise volume a part of the sky reads, from the field's z: the sky is cut into bands at 8 levels
// of it, a few hundred blocks across, and each band reads the volume turned about the vertical and shifted, so the
// billows' repeat never lines up from one band to the next. x: the band; y: how far to blend toward the next band's
// read, over only the last quarter before the border, so most of the sky reads one volume at its full contrast.
vec2 cumulusRegion(float fieldZ) {
    float r = clamp(fieldZ, 0.0, 1.0) * 8.0;
    float k = floor(r);
    return vec2(k, smoothstep(0.75, 1.0, r - k));
}

// The volume coordinate c (in billow cells of whichever unit the caller divides by: the body for the billows, the grain
// for the wear) as band k reads it: turned by the golden angle per band and shifted.
vec3 cumulusRegionRead(vec3 c, float k) {
    float a = k * 2.39996;
    float s = sin(a);
    float co = cos(a);
    return vec3(co * c.x - s * c.z, c.y, s * c.x + co * c.z) + fract(k * vec3(0.618034, 0.414214, 0.732051)) * 8.0;
}

// Two reads mixed with the contrast of one: mixed plainly, the shapes would thin along the borders.
vec4 cumulusRegionBlend(vec4 a, vec4 b, float w) {
    return clamp((mix(a, b, w) - 0.5) * inversesqrt(w * w + (1.0 - w) * (1.0 - w)) + 0.5, 0.0, 1.0);
}

// The noise volume, from the pack's 2D noise: c is in units of the cell it is read at (32 to a tile of noisetex). The
// height is read as slices of the texture, each moved across it, mixed between the two nearest (as Complementary
// Reimagined does). One slice step is a quarter of a cell. x: the billows (value noise); y, z, w: the wear, inverted
// cellular noise at two, four and eight times the frequency of the noise's own cells (w is finer value noise here).
vec4 cumulusNoise2D(vec3 c) {
    float z = c.y * 4.0;
    float iz = floor(z);
    float fz = z - iz;
    // Eased between the slices, so the step from one to the next never shows as a crease.
    fz = fz * fz * (3.0 - 2.0 * fz);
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

#if defined CUMULUS_NOISE_3D && !defined CLOUDS_NO_MARCH
// The volume shadowcomp1 bakes: 8 cells to a 128-texel tile (at Cumulus Size 1, 1152 blocks for the billows, read in
// body units, and 640 for the wear, read in grain units), stored 129 wide so a clamped read still repeats.
uniform sampler3D cloud_noise_sampler;

vec3 cumulusVolumeAt(vec3 c) {
    return (0.5 + fract(c / 8.0) * 128.0) / 129.0;
}

float cumulusBaseAt(vec3 c) {
    return texture3D(cloud_noise_sampler, cumulusVolumeAt(c)).r;
}

vec4 cumulusNoiseAt(vec3 c) {
    return texture3D(cloud_noise_sampler, cumulusVolumeAt(c));
}
#else
// The billows alone, for the light's reads toward the sun and wide steps.
float cumulusBaseAt(vec3 c) {
    float z = c.y * 4.0;
    float iz = floor(z);
    float fz = z - iz;
    fz = fz * fz * (3.0 - 2.0 * fz);
    vec2 uv = c.xz / 32.0;
    return mix(texture2D(noisetex, uv + vec2(23.0, 29.0) * mod(iz, 128.0) / 256.0).r,
               texture2D(noisetex, uv + vec2(23.0, 29.0) * mod(iz + 1.0, 128.0) / 256.0).r, fz);
}

vec4 cumulusNoiseAt(vec3 c) {
    return cumulusNoise2D(c);
}
#endif

// The billows at c (in billow cells) as the sky's region reads them (cumulusRegion), blended across its border.
float cumulusBase(vec3 c, vec2 region) {
    float v = cumulusBaseAt(cumulusRegionRead(c, region.x));
    if (region.y > 0.0) {
        v = cumulusRegionBlend(vec4(v), vec4(cumulusBaseAt(cumulusRegionRead(c, region.x + 1.0))), region.y).x;
    }
    return v;
}

vec4 cumulusNoise(vec3 c, vec2 region) {
    vec4 v = cumulusNoiseAt(cumulusRegionRead(c, region.x));
    if (region.y > 0.0) {
        v = cumulusRegionBlend(v, cumulusNoiseAt(cumulusRegionRead(c, region.x + 1.0)), region.y);
    }
    return v;
}

// The wind heading of the Wind Direction option in the world's xz plane (x along x, y along z): agClouds.z in degrees
// from east toward south. The clouds drift along -axes, not along them (see cumulusUpwind()).
vec3 cumulusWindAxes() {
    float a = radians(agClouds.z);
    return vec3(cos(a), sin(a), 0.0);
}

// The way the clouds come from, in the world, one block long: the field is read at worldPos + cloudWind(), and the
// wind grows along cumulusWindAxes(), so the shapes travel along -axes and what lies at +axes now reaches a point
// later. (Wind Direction thus names where the wind blows from.)
vec3 cumulusUpwind() {
    vec3 axes = cumulusWindAxes();
    return vec3(axes.x, 0.0, axes.y);
}

// Fibres for the wisps at q (in grain cells): the wear's second channel read with the volume turned into the wind and
// stretched three times along it and drawn in by half across, so the strands lie long and thin downwind.
float cumulusFibre(vec3 q, vec2 region) {
    vec3 axes = cumulusWindAxes();
    float along = q.x * axes.x + q.z * axes.y;
    float across = q.z * axes.x - q.x * axes.y;
    return cumulusNoise(vec3(along * 0.33333334, q.y, across * 1.5), region).y;
}

// A hash of a number, 0..1.
float cumulusHash(float n) {
    return fract(sin(n * 12.9898 + 4.1414) * 43758.5453);
}

// Lightning in a thunderstorm: now and then a flash deep in the clouds somewhere round the player lights them from
// inside, white-blue, flickering twice in a third of a second. Time is cut into six-second slots; each slot has a
// flash as surely as the storm is strong. It runs on the frame clock, so it flashes even when the day stands still.
vec3 cloudLightning(vec3 worldPos) {
    if (thunderStrength <= 0.0) {
        return vec3(0.0);
    }
    float slot = floor(frameTimeCounter / 6.0);
    if (cumulusHash(slot) >= thunderStrength) {
        return vec3(0.0);
    }
    float s = frameTimeCounter - slot * 6.0 - cumulusHash(slot + 0.31) * 5.0;
    if (s < 0.0 || s > 0.3) {
        return vec3(0.0);
    }
    float envelope = exp(-s * 20.0) + 0.7 * step(0.12, s) * exp(-(s - 0.12) * 25.0);
    float angle = cumulusHash(slot + 0.57) * 6.2832;
    vec2 at = cameraPosition.xz + vec2(cos(angle), sin(angle)) * (200.0 + 1300.0 * cumulusHash(slot + 0.73));
    vec3 flash = vec3(at.x, cloudAltitude() + 30.0 + 50.0 * cumulusHash(slot + 0.91), at.y);
    return vec3(0.75, 0.82, 1.0) * 6.0 * envelope * exp(-length(worldPos - flash) / 70.0);
}

// How much cloud there is at a point of the world: 0 in clear air, 1 deep in a cloud. detail (0..1) wears the edges
// into billows. stepSize is how far apart the reads round this one are, in blocks: noise finer than that would be
// hit or missed from one read to the next (bands when turning), so each part of the shape gives way to its average
// as the reads spread past it, the wear first, then the puffs, then the towers. wisps is how much the edges fray and
// lone wisps lie in clear air (cumulusDensity gives Wisps there; the light's reads toward the sun none).
float cumulusShape(vec3 worldPos, float detail, float stepSize, float wisps) {
    vec3 field = cumulusField(worldPos.xz);
    // In the mountains the morning's stable air holds the clouds back, and the afternoon's warmth builds them up.
    float mountain = clamp(agMountainRange, 0.0, 1.0);
    float building = mountain * mountainAfternoon();
    float towers = clamp(field.x + 0.35 * building, 0.0, 1.0);
    float vary = cumulusTopVary(worldPos.xz);
    float h = (worldPos.y - cloudAltitude()) / cumulusTopFrom(towers, vary);
    if (h < 0.0 || h > 1.0) {
        return 0.0;
    }
    // Flat bases, and the cloud drawn in as it rises: only the densest billows reach high, so the heads come out
    // rounded. Puffs keep their width most of the way up and round off over the top, so they come out wider than
    // they are deep; towers keep their width further up still.
    // The billows above the threshold span about 0.15 of the noise's range, so the dome climbs about that far.
    float dome = mix(0.02 * h + 0.16 * h * h * h, 0.3 * h * h * h, towers) + 0.5 * (1.0 - smoothstep(0.0, 0.05, h));
    // Cloud Coverage (agAirMix.y), rain and thunder fill the sky; towers stand in cloudier air.
    float cover = clamp(0.36 + (agAirMix.y - 1.0) * 0.2 + 0.25 * rainStrength + 0.15 * thunderStrength
        + 0.12 * towers + 0.3 * field.y + 0.1 * building - 0.1 * mountain * mountainMorning(), 0.02, 0.95);
    float threshold = 1.0 - cover + dome;

    float body = cumulusBody();
    float grain = cumulusGrain();
    vec3 p = worldPos + vec3(cloudWind().x, 0.0, cloudWind().y);
    // A slow warp that changes with the boiling, so the shapes do not only slide.
    vec2 warp = texture2D(noisetex, p.xz / 4096.0 + cumulusTime() * 0.0004).rg - 0.5;
    p.xz += warp * 60.0;
    float puffFade = smoothstep(0.25, 0.5, stepSize / body);
    float towerFade = smoothstep(0.25, 0.5, stepSize / (4.0 * body));
    // The billows change over the cloud's height two and a half times faster than across it, so the shapes swell and
    // pull in as they rise instead of standing as one outline drawn upward.
    // Puff-sized billows everywhere; where towers grow, a column four times as wide carries them, so a tower's sides
    // bulge with billows of their own instead of rising as smooth walls.
    vec2 region = cumulusRegion(field.z);
    float billows = mix(cumulusBase(p / body, region), 0.5, puffFade);
    float base = billows;
    if (towers > 0.001) {
        float column = mix(cumulusBase(p * vec3(1.0, 2.0, 1.0) / (4.0 * body), region), 0.5, towerFade);
        base = mix(billows, 0.6 * column + 0.4 * billows, towers);
    }
    // Reads further apart than the billows see the share of the sky they cover, not single billows. The noise's spread
    // (about 0.13) is taken from the billows as they fade, so the edge widens by as much: together they stay the
    // normal curve the near reads see (about 0.14 wide), and the sky keeps the same cover at every distance instead
    // of thinning into a band where the fade is half done. Close by, where the reads are a few blocks apart and the
    // history steadies them, the edge is drawn sharp.
    float keep = 1.0 - mix(puffFade, towerFade, towers);
    float spread = mix(0.03, sqrt(0.0693 - 0.0597 * keep * keep), smoothstep(2.0, 16.0, stepSize));
    // Billows on the billows: rounded bumps half, a quarter and an eighth of the grain (the volume's cellular noise,
    // highest at each cell's middle and creased between), so the edges grow lobes of their own. They only move the
    // edge, so they are read only where it is within their reach; each gives way to its average as the reads spread
    // past half its size, as the wear does.
    vec4 n = vec4(0.5);
    bool read = false;
    vec3 q = (p + vec3(0.0, 0.6, 0.0) * cumulusTime()) / grain;
    // The cellular noise seldom strays past 0.2 and 0.8, so the bumps reach about 0.12 either way.
    if (CUMULUS_BILLOW_OCTAVES > 0 && detail > 0.0 && abs(base - threshold) < spread + 0.12) {
        n = cumulusNoise(q, region);
        read = true;
        float size = 0.5;
        float amount = 0.12;
        float bumps = 0.0;
        for (int k = 0; k < CUMULUS_BILLOW_OCTAVES; k++) {
            float octave = k == 0 ? n.y : (k == 1 ? n.z : n.w);
            bumps += (octave - 0.5) * 2.0 * amount * (1.0 - smoothstep(0.25, 0.5, stepSize / (size * grain)));
            size *= 0.5;
            amount *= 0.5;
        }
        base += bumps * detail;
    }
    // Wisps (only for reads with detail): frayed edges where clouds tear, the fibres moving the edge in and out as the
    // bumps do, so the frayed edge stays as soft as any other. They give way as the reads spread from a quarter to half
    // of the grain apart (20 to 40 blocks at Cumulus Size 1), so a far horizon does not sparkle with them. They reach 0.075 of the billows' range either way at
    // most, so they are read only where the edge is within that.
    float fibreFade = 1.0 - smoothstep(0.25, 0.5, stepSize / grain);
    if (wisps * fibreFade > 0.0 && abs(base - threshold) < spread + 0.075 * wisps * fibreFade) {
        // Ragged bases (more in rain), the sheared tops of storm towers, the downwind side (where the billows a half
        // body upwind are denser than here), and dying puffs where the sky is clearing. The rounded heads of
        // fair-weather puffs (mid-height, upwind side, full sky) are not frayed at all, so they keep their shape.
        float upwind = mix(cumulusBase((p + cumulusUpwind() * 0.5 * body) / body, region), 0.5, puffFade);
        float where = max(max((1.0 - smoothstep(0.0, 0.3, h)) * (1.0 + rainStrength),
                              smoothstep(0.7, 0.95, h) * towers * thunderStrength),
                          max(clamp((upwind - billows) * 8.0, 0.0, 1.0), 1.0 - smoothstep(-0.2, 0.1, field.y)));
        float fray = wisps * fibreFade * min(where, 1.0);
        base += (cumulusFibre(q, region) - 0.5) * 0.15 * fray;
    }
    float density = smoothstep(threshold - spread, threshold + spread, base);
    // Thinned away over the top fifth of the local top, so even the densest billows round off before it instead of
    // being cut flat there.
    density *= 1.0 - smoothstep(0.8, 1.0, h);
    float lone = 0.0;
    if (wisps * fibreFade > 0.0 && density <= 0.0) {
        // Lone wisps in clear air, in sparse patches a few clouds apart, low in the layer: up to 0.6 of a puff's top,
        // thickest half way up that band.
        float hp = (worldPos.y - cloudAltitude()) / cumulusTopFrom(0.0, vary);
        if (hp < 0.6) {
            float mask = smoothstep(0.62, 0.78, texture2D(noisetex, (worldPos.xz + cloudWind()) / (48.0 * body)).b);
            if (mask > 0.0) {
                float profile = sin(3.14159265 * clamp(hp * 1.6666666, 0.0, 1.0));
                lone = 0.05 * wisps * fibreFade * mask * profile * smoothstep(0.55, 0.75, cumulusFibre(q, region));
                density = max(density, lone);
            }
        }
    }
    if (density <= 0.0) {
        return 0.0;
    }
#ifdef CLOUD_GROUND
    // The gap round the ground frays with the billows.
    density *= cloudWrap(worldPos, 16.0 * clamp(billows - 0.5, -0.25, 0.25));
#endif
    // A lone wisp is all edge already: the wear below would only take it away.
    if (density <= 0.0 || detail <= 0.0 || lone > 0.0) {
        return density;
    }
    if (!read) {
        n = cumulusNoise(q, region);
    }
    // Wear: the edges torn into scraps and wisps, mostly at the base (ragged undersides), little at the head, where
    // the billows grown above keep it round. It rises through the cloud with the boiling. Each octave gives way when
    // the reads spread past half its size.
    float w = (1.0 - n.y) * 0.6 * (1.0 - smoothstep(0.25, 0.5, stepSize / grain))
            + (1.0 - n.z) * 0.4 * (1.0 - smoothstep(0.12, 0.25, stepSize / grain));
    float wear = w * 0.43 * detail * mix(1.0, 0.3, h);
    return clamp((density - wear) / (1.0 - wear), 0.0, 1.0);
}

// The density the march's reads see: with the Wisps option's wisps where they have detail.
float cumulusDensity(vec3 worldPos, float detail, float stepSize) {
    return cumulusShape(worldPos, detail, stepSize, agWisps.x * detail);
}

// The density the light's reads toward the sun see: the same shape without wisps, so wisps neither shade the cloud
// nor cost the light anything; a wisp is lit as thin cloud is.
float cumulusLightDensity(vec3 worldPos, float detail, float stepSize) {
    return cumulusShape(worldPos, detail, stepSize, 0.0);
}
#endif
