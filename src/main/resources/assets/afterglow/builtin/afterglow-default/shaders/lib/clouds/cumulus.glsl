#ifndef CLOUDS_CUMULUS_GLSL
#define CLOUDS_CUMULUS_GLSL
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/cumulus.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.
#include "/lib/clouds/common.glsl"
#include "/lib/clouds/ground.glsl"
#include "/lib/clouds/clusters.glsl"
// A value no driver may compute other than as written (no regrouping, no fused multiply-add): precise, in a program
// that defines CUMULUS_PRECISE as that before including this (GLSL 4.00 up: the fragment programs are older and go
// without; the march's GLSL reference in Afterglow's tests defines it).
#ifndef CUMULUS_PRECISE
#define CUMULUS_PRECISE
#endif
// Cumulus clouds: small fair-weather puffs, and here and there great towers rising a hundred blocks and more, their
// heads rounded and their edges worn into billows. They come in clusters, each with a place in the world and a life
// of its own (lib/clouds/clusters.glsl): which parts of the sky hold puffs, which towers and which nothing is read
// from them, so a tower flown toward stays a tower. Where there are no clusters (no images, or Shadows off) a slow
// noise fixed in the world sets it instead. The shapes boil slowly as they drift (Turbulence), faster in rain and
// thunder.

// Giants: where Cumulus comes in clusters, the far ones' towers grow many times today's size (each cluster's size,
// lib/clouds/clusters.glsl), into banks that stand over the horizon. From High Cloud Quality up: they need a second
// march through the deep layer above the puffs (lib/clouds.glsl).
#if defined CLOUD_CLUSTERS && CLOUD_QUALITY >= 3
#define CUMULUS_GIANTS
#endif
// Shelves: thin, ragged sheets of cloud across some of the giants (cumulusShelf), so a giant is seen partly veiled.
#ifdef CUMULUS_GIANTS
#define CUMULUS_SHELVES
#endif
// Deep shade: a giant is darker below, and a bank shades the bank behind it from the sun (cumulusMassToSun).
#ifdef CUMULUS_GIANTS
#define CUMULUS_DEEP_SHADE
#endif
// Anvils: the tallest giants stop at a tropopause (cumulusTropopause), as storm clouds stop where the air above
// stops rising, and spread a thin slab of ice downwind there (cumulusAnvilAmount).
#ifdef CUMULUS_GIANTS
#define CUMULUS_ANVILS
#endif

// Giant Form (agGiantForm, docs/superpowers/specs/2026-12-03-afterglow-cumulus-giants-design.md): a giant drawn as a
// storm tower. How much cover it gains (cumulusCover), and its stem's dome: the threshold climbs GIANT_STEM_RISE·h +
// GIANT_STEM_TAPER·h³ up its local top h, so the stem stays broad and tapers only toward the head.
const float GIANT_STEM_COVER = 0.09;
const float GIANT_STEM_RISE = 0.05;
const float GIANT_STEM_TAPER = 0.15;
// Its head (stage 2): above GIANT_HEAD_FROM of the tropopause, where a real storm's top freezes (near -30 °C, some
// 0.7-0.75 of the way to the tropopause in a summer atmosphere), its edge softens to GIANT_HEAD_SPREAD times its
// flanks' by 0.95 of it and its bumps fade (calvus: "a whitish mass without sharp outlines").
const float GIANT_HEAD_FROM = 0.75;
const float GIANT_HEAD_SPREAD = 2.0;
// Its wear: a storm tower's flanks are "well-defined and strongly shaded projections and domes" (WMO, Cumulus
// congestus), so the scraps the wear tears from an edge (half and a quarter of a billow) are GIANT_WEAR of a puff's
// there, as its bumps of those sizes are (size^0.65 below its columns); its base, "fairly often ragged", keeps them.
const float GIANT_WEAR = 0.12;

// How far out Cumulus clouds are drawn, in blocks (Cumulus Distance).
const float CUMULUS_FAR = float(CUMULUS_DISTANCE);

// How many sizes of billows grow on the billows' edges (Cloud Quality), each half the one before. They all come from
// one more read of the noise volume per step, which Medium cannot afford within its budget: from High up only.
#if CLOUD_QUALITY <= 2
const int CUMULUS_BILLOW_OCTAVES = 0;
#else
const int CUMULUS_BILLOW_OCTAVES = 3;
#endif

// The width of a puff's billows, in blocks (the noise's largest cell), scaled by Cumulus Size (agCumulus.x); the
// towers' are four times as wide. Each band of the sky reads it at a size of its own about this (cumulusRegionSize).
float cumulusFeature() {
    return 80.0 * agCumulus.x;
}

// Time for the shapes' boiling: game seconds sped up by Turbulence (agCumulus.w), and more in rain and thunder.
float cumulusTime() {
    return cloudTime() * agCumulus.w * (1.0 + rainStrength + 2.0 * thunderStrength);
}

// noisetex at uv, filtered by hand in float from its four nearest texels, repeating. A filtered read of an 8-bit
// texture may come back rounded to 8 bits (llvmpipe's do): the slow field (cumulusField) is then terraced in steps
// of 1/255, and cumulusRegion's blend magnifies a step of z up to some fifty times, into a wall of changed billows
// standing the full height of the clouds (seen as vertical streaks in their light).
vec4 cumulusFieldNoise(vec2 uv) {
    vec2 size = vec2(textureSize(noisetex, 0));
    vec2 t = uv * size - 0.5;
    vec2 f = floor(t);
    vec2 w = t - f;
    ivec2 a = ivec2(mod(f, size));
    ivec2 b = ivec2(mod(f + 1.0, size));
    return mix(mix(texelFetch(noisetex, a, 0), texelFetch(noisetex, ivec2(b.x, a.y), 0), w.x),
               mix(texelFetch(noisetex, ivec2(a.x, b.y), 0), texelFetch(noisetex, b, 0), w.x), w.y);
}

// The slow noise the whole cloud field follows at a point (wind included): x how much it grows towers, y a broad
// swing in how cloudy the sky is, so the clouds gather in some parts of the sky and thin in others, z which region of
// the noise volume the shapes there are read from (cumulusRegion).
vec3 cumulusField(vec2 xz) {
    vec4 n = cumulusFieldNoise((xz + cloudWind()) / (32000.0 * agCumulus.x));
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

// How much a cluster reading (clusterAt) grows towers: its own, and more over the mountains in the afternoon.
float cumulusTowers(vec4 cluster) {
    return clamp(cluster.x + 0.35 * clamp(agMountainRange, 0.0, 1.0) * mountainAfternoon(), 0.0, 1.0);
}

// The local cloud top above the base, in blocks: puffs 40 deep (Cloud Thickness, agClouds.w), towers up to 150
// (Tower Height, agCumulus.z), half as tall again in a thunderstorm. A noise a few clouds wide, drifting with them,
// raises or lowers it by up to 15%, so neighbouring clouds don't share one ceiling. topScale is the cluster's: lower
// while it builds and as it sinks away, and for the morning's flat clouds. size is the cluster's too (cumulusSize):
// a giant's towers rise that many times as high. vary is that noise's read (cumulusTopVary), so the shape can work
// out the top of a puff and of its own cloud from one read.
float cumulusTopVary(vec2 xz) {
    return texture2D(noisetex, (xz + cloudWind()) / (1500.0 * agCumulus.x)).g;
}

// Giant Form: a giant's top takes none of that noise. Its finest octaves are texel-sized (about 6 blocks), a block or
// two on a puff's or a tower's top but tens of blocks on a giant's, which combed its head into vertical teeth; its head
// is flat under the tropopause, and its body's shapes give it its relief (report C3).
float cumulusTopFrom(float towers, float topScale, float size, float vary) {
    float top = mix(40.0 * agClouds.w, 150.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength) * size, towers) * topScale;
    float form = towers * smoothstep(1.5, 3.0, size) * agGiantForm;
    if (form > 0.0) {
        CUMULUS_PRECISE float calm = mix(clamp(vary, 0.0, 1.0), 0.5, form);
        vary = calm;
    }
    return top * (1.0 + 0.3 * (clamp(vary, 0.0, 1.0) - 0.5));
}

float cumulusTop(float towers, float topScale, float size, vec2 xz) {
    return cumulusTopFrom(towers, topScale, size, cumulusTopVary(xz));
}

// A cluster reading's size as it is drawn: 1 where there are no giants.
float cumulusSize(vec4 cluster) {
#ifdef CUMULUS_GIANTS
    return max(cluster.z, 1.0);
#else
    return 1.0;
#endif
}

// Giant Form: how much the cloud at worldPos is a giant's, for which shapes draw it (cumulusBody): of the cloud the
// four cells round the point give it there (each cell's cover, weighted as clusterAt's filtered read weights it, and
// only up to that cell's own top, fading over its top fifth as the cloud does), the giants' share. 1 right out to the
// edge of a giant facing clear sky, where its towers fade (drawn by them, its skin was half a puff's: report C3, "The
// dapples"), and above the tops of the towers and puffs round it; blended where its cloud meets theirs, below their
// tops; nothing in a puff's cell. Built from the read's weights alone, so it never jumps over the ground (read off the
// size, it jumped from 0 to 1 where the size falls back to the blended read: straight walls standing the cloud's
// height). field and cluster are cumulusField and clusterAt there.
float cumulusGiantShapes(vec3 worldPos, vec3 field, vec4 cluster) {
#if defined CUMULUS_GIANTS && !defined CLUSTER_WRITER
    vec2 f = clusterCellAt(worldPos.xz) - clusterBase() + (field.yz - vec2(0.0, 0.5)) * 0.7 - 0.5;
    float above = worldPos.y - cloudAltitude();
    vec2 first = floor(f);
    vec2 t = f - first;
    float cloud = 0.0;
    float giants = 0.0;
    for (int i = 0; i < 4; i++) {
        vec2 corner = vec2(float(i & 1), float(i >> 1));
        vec2 w2 = mix(1.0 - t, t, corner);
        vec4 cell = clusterTexel(ivec2(first + corner));
        float size = cell.r > 0.01 ? cell.b / cell.r : 1.0;
        // A giant's cell counts whole, its own or one it lends a share of itself to (clusterLent, a quarter at its
        // corners): its towers there are thin only because the share fades toward the giant's edge, which the cover's
        // weight already gives. (Weighted by those towers, the giant's rim drew puffs' billows: dapples again.)
        float towers = max(smoothstep(0.1, 0.55, cell.r), step(0.01, cell.r) * smoothstep(1.5, 3.0, size));
        float top = mix(40.0 * agClouds.w, 150.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength) * size, towers) * cell.a;
        float c = w2.x * w2.y * smoothstep(0.1, 0.45, cell.g) * (1.0 - smoothstep(0.8, 1.0, above / max(top, 1.0)));
        cloud += c;
        giants += c * towers * smoothstep(1.5, 3.0, size);
    }
    // (Where the cells hold too little cloud for any to form, under 0.1, the share fades with it instead of jumping.)
    return giants / max(cloud, 0.1);
#else
    return 0.0;
#endif
}

// The top of the tallest cloud of today's size there can be (the most cumulusTop raises it): the puffs and the
// ordinary towers all lie below it, in the low layer the march goes through finely.
float cumulusLowTop() {
    return cloudAltitude() + 1.15 * max(40.0 * agClouds.w, 150.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength));
}

// The top of the tallest giant there can be: the largest size a cluster is born with (Giant Size, agCloudMix2.y;
// with no Far Clouds, the near towers'; clusterBirth). The same as cumulusLowTop where there are no giants.
float cumulusLayerTop() {
#ifdef CUMULUS_GIANTS
    float size = agCloudMix.y > 0.0 ? clamp(1.0 + (CLUSTER_GIANT - 1.0) * agCloudMix2.y, 1.0, CLUSTER_GIANT) : 1.5;
    return cloudAltitude() + 1.15 * max(40.0 * agClouds.w, 150.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength) * size);
#else
    return cumulusLowTop();
#endif
}

#ifdef CUMULUS_ANVILS
// The tropopause, in blocks above the base: the tallest giants stop a little above it (cumulusBody), 0.6 of the
// tallest a giant could grow without it (cumulusLayerTop; 2,700 blocks at the defaults).
float cumulusTropopause() {
    return 0.6 * (cumulusLayerTop() - cloudAltitude()) / 1.15;
}

// A cloud's local top (cumulusTop) as it is drawn, giant the share of a giant it is: Anvils (agCloudMix2.z) stops a
// giant's top at 1.06 times the tropopause. At 0 the mix weight is exactly 0, so the top is left bit for bit.
float cumulusCappedTop(float top, float giant) {
    return mix(top, min(top, 1.06 * cumulusTropopause()), giant * step(0.0001, agCloudMix2.z));
}
#endif

#ifdef CUMULUS_DEEP_SHADE
// How much of a giant the cloud is at the point cumulusHeightIn last read, for the light under it (lib/clouds/march.glsl).
float cumulusGiantHere = 0.0;
#endif

// How far up its own cloud a point is: 0 at the base, 1 at the local top.
float cumulusHeightIn(vec3 worldPos) {
    vec4 cluster = clusterAt(worldPos.xz, cumulusField(worldPos.xz));
#ifdef CUMULUS_DEEP_SHADE
    cumulusGiantHere = cumulusTowers(cluster) * smoothstep(1.5, 3.0, cumulusSize(cluster));
#endif
    float top = cumulusTop(cumulusTowers(cluster), cluster.w, cumulusSize(cluster), worldPos.xz);
#ifdef CUMULUS_ANVILS
    // The top the body is drawn to (cumulusBody), so a capped giant's head reads 1.
    top = cumulusCappedTop(top, cumulusTowers(cluster) * smoothstep(1.5, 3.0, cumulusSize(cluster)));
#endif
    return clamp((worldPos.y - cloudAltitude()) / top, 0.0, 1.0);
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

// Size Variety (agWisps.z): how large band k's shapes are against the usual (cumulusFeature), from about 0.7 to 1.4
// times at Size Variety 1 (0.5 to 2 at 2; all 1 at 0), each band its own, so one stretch of sky carries small, busy
// clouds and the next broad, smooth ones. The sizes are fixed in the world (a size that changed with time would slide
// the shapes far from the world's origin), and the bands' border blends one size into the next with their reads.
float cumulusRegionSize(float k) {
    return exp2(agWisps.z * 0.5 * (2.0 * fract(k * 0.618034 + 0.31) - 1.0));
}

// The size the shapes at a region (cumulusRegion) are read at, blended across its border as the reads are.
float cumulusRegionScale(vec2 region) {
    return mix(cumulusRegionSize(region.x), cumulusRegionSize(region.x + 1.0), region.y);
}

// The volume coordinate c (in billow cells) as band k reads it: at the band's size, turned by the golden angle per
// band and shifted.
vec3 cumulusRegionRead(vec3 c, float k) {
    float a = k * 2.39996;
    float s = sin(a);
    float co = cos(a);
    c /= cumulusRegionSize(k);
    return vec3(co * c.x - s * c.z, c.y, s * c.x + co * c.z) + fract(k * vec3(0.618034, 0.414214, 0.732051)) * 8.0;
}

// Two reads mixed with the contrast of one: mixed plainly, the shapes would thin along the borders.
vec4 cumulusRegionBlend(vec4 a, vec4 b, float w) {
    return clamp((mix(a, b, w) - 0.5) * inversesqrt(w * w + (1.0 - w) * (1.0 - w)) + 0.5, 0.0, 1.0);
}

// The noise volume, from the pack's 2D noise: c is in units of the billows' cell (32 to a tile of noisetex). The
// height is read as slices of the texture, each moved across it, mixed between the two nearest (as Complementary
// Reimagined does). One slice step is a quarter of a cell. x: the billows (value noise); y, z, w: the wear, inverted
// cellular noise at two, four and eight times the billows' frequency (w is finer value noise here).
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
// The volume shadowcomp1 bakes: 8 billow cells to a 128-texel tile (768 blocks at Cumulus Size 1), stored 129 wide so
// a clamped read still repeats.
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

// The heading of the Wind Direction option in the world's xz plane: agClouds.z in degrees from east toward south, the
// way the clouds travel (cloudWind() grows the other way). Only its line matters to the fibres, not which way along.
vec2 cumulusWindAxes() {
    float a = radians(agClouds.z);
    return vec2(cos(a), sin(a));
}

// Fibres for the wisps at q (in billow cells): the wear's second channel read with the volume turned into the wind,
// stretched three times along it and drawn in by half across, so the strands lie long and thin downwind.
float cumulusFibre(vec3 q, vec2 region) {
    vec2 axes = cumulusWindAxes();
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

// How cloudy the air is where a cluster reading (clusterAt) with these towers (cumulusTowers) is: the share of the
// billows that become cloud. Cloud Coverage (agAirMix.y), rain and thunder fill the sky; towers stand in cloudier
// air; in the mountains the morning's stable air holds the clouds back, and the afternoon's warmth builds them up.
float cumulusCover(vec4 cluster, float towers) {
    float mountain = clamp(agMountainRange, 0.0, 1.0);
    // Towers near the player stand apart, with sky between them: packed as close as a giant's mass they would be
    // one dark ceiling from below. A giant, far off, is a solid bank.
    float packed = towers * mix(0.03, 0.12, smoothstep(1.5, 3.0, cumulusSize(cluster)));
    float cover = 0.36 + (agAirMix.y - 1.0) * 0.2 + 0.25 * rainStrength + 0.15 * thunderStrength + packed
        + cluster.y + 0.1 * mountain * mountainAfternoon() - 0.1 * mountain * mountainMorning();
    // Giant Form (agGiantForm): a giant is one dense tower, drawn whole whatever the day's coverage (giants are born
    // only where the day grows towers, so one standing on a thin day was born before it thinned). Only where it is
    // on, as every Giant Form change is, so at 0 the cover is today's to the bit.
    float form = towers * smoothstep(1.5, 3.0, cumulusSize(cluster)) * agGiantForm;
    if (form > 0.0) {
        // Precise, as the warp: no driver may fuse Giant Form's sums differently in the two builds of the march.
        CUMULUS_PRECISE float kept = (max(agAirMix.y, 1.0) - agAirMix.y) * 0.2 * form + GIANT_STEM_COVER * form;
        cover += kept;
    }
    return clamp(cover, 0.02, 0.95);
}

#ifdef CUMULUS_DEEP_SHADE
// How many blocks of giant cloud lie between a point and the sun beyond from blocks along the way (toSun, world
// space), where the reads through the cloud itself end: an estimate from the cluster map, which holds how cloudy
// each cluster is, how big and how tall. Three reads of the map, each over twice as far as the last (to some eleven
// thousand blocks), each counted as cloud over its stretch where the way to the sun passes under the head of a giant
// there. No reads of the clouds' shapes: this is the broad shade one bank casts on the bank behind it when the sun
// is low, and a very tall giant on its own base.
float cumulusMassToSun(vec3 worldPos, vec3 toSun, float from) {
    // Far Clouds at 0: no giants.
    if (agCloudMix.y <= 0.0) {
        return 0.0;
    }
    float level = 1.0 - toSun.y * toSun.y;
    float mass = 0.0;
    float last = from;
    for (int i = 0; i < 3; i++) {
        float at = last * 2.2;
        // (Without the slow noise that moves the clusters off their grid: a few hundred blocks, this far away.)
        vec4 cluster = clusterAt(worldPos.xz + toSun.xz * at, vec3(0.0, 0.0, 0.5));
        float towers = cumulusTowers(cluster);
        float size = cumulusSize(cluster);
        float top = mix(40.0 * agClouds.w, 150.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength) * size, towers) * cluster.w;
        // How far up that cluster the way to the sun passes: the ground curves away under it as it goes.
        float h = (worldPos.y + toSun.y * at + at * at * level / (2.0 * CLOUD_EARTH_RADIUS) - cloudAltitude()) / top;
        // Giants only, where they are cloudy, and less toward their heads, which stand apart with sky between.
        float share = towers * smoothstep(1.5, 3.0, size) * smoothstep(0.3, 0.6, cumulusCover(cluster, towers))
            * step(0.0, h) * (1.0 - smoothstep(0.4, 0.8, h));
        mass += share * (at - last);
        last = at;
    }
    return mass;
}
#endif

#ifdef CUMULUS_SHELVES
// How far downwind of its giant a shelf stands out, in cluster cells. Short enough that every point of a shelf still
// reads its giant's size from the cluster map where it is (the gate in cumulusShelfAt).
const float CUMULUS_SHELF_REACH = 0.3;

// How much of a giant the cluster map keeps in one cell (a whole cell number, as clusterAt's filter blends them): its
// towers and its size, read as cumulusShelfAt's gate reads them; 0 outside the map.
float cumulusCellGiant(vec2 cell) {
    ivec2 texel = ivec2(cell - clusterBase());
    if (texel.x < 0 || texel.y < 0 || texel.x >= int(CLUSTER_SIZE) || texel.y >= int(CLUSTER_SIZE)) {
        return 0.0;
    }
    vec4 now = texelFetch(cloud_cluster_now_sampler, texel, 0);
    float size = now.r > 0.01 ? now.b / now.r : 1.0;
    return smoothstep(0.1, 0.55, now.r) * smoothstep(1.5, 3.0, size);
}

// Which giant a cell's shelves belong to, for their hashes: the cell itself, or with Giant Form on, where the cell
// holds a giant, that giant's size (to an eighth), which the keeper lends the giant's neighbours unchanged
// (clusterLent): the cells of one wide giant then choose alike, so it carries one shelf right across it, or none.
// (By the cell, a giant spread over nine cells took nine choices: shelves over parts of it, edged along the cells.)
vec2 cumulusShelfSeed(vec2 cell) {
    if (agGiantForm <= 0.0) {
        return cell;
    }
    ivec2 texel = ivec2(cell - clusterBase());
    if (texel.x < 0 || texel.y < 0 || texel.x >= int(CLUSTER_SIZE) || texel.y >= int(CLUSTER_SIZE)) {
        return cell;
    }
    vec4 now = texelFetch(cloud_cluster_now_sampler, texel, 0);
    float size = now.r > 0.01 ? now.b / now.r : 1.0;
    return size < 1.5 ? cell : vec2(floor(size * 8.0 + 0.5), -7.0);
}

// How much of a giant's shelf there is at a point, 0 to 1, before its edge is torn (cumulusShelf). About half the
// giants carry one or two: flat sheets a few tens of blocks deep, at about a third and two thirds of the giant's
// full height, each cluster's at heights of its own. A shelf lies where its cluster is, moved downwind, so it stands
// out past the giant on that side; it comes once the giant has grown to its height and goes as it sinks, and rain
// has none. field and cluster are cumulusField and clusterAt at the point. Away from giants it reads nothing; near
// one, the cluster map once more.
float cumulusShelfAt(vec3 worldPos, vec3 field, vec4 cluster) {
    float above = worldPos.y - cloudAltitude();
    // A reading's size is its cluster's right across it, fringe included: no giant here, no shelf.
    if (cluster.z < 1.5 || above <= 0.0 || rainStrength >= 1.0) {
        return 0.0;
    }
    vec2 upwind = -normalize(clusterVelocity() + vec2(1e-4, 0.0));
    vec2 at = worldPos.xz + upwind * CUMULUS_SHELF_REACH * clusterCell();
    // Which of the cells round that point carry shelves, and at what heights: each cell's own, weighted as the
    // cluster map's filtered read weights the cells (clusterAt), and by how much of a giant each holds, so a giant
    // carries its own cell's shelf right across it, at one height, or none. (Weighted by the read alone, a giant
    // whose cell drew none took a strip of a neighbour's along their shared edge: straight lines in the sky.)
    vec2 f = clusterCellAt(at) + (field.yz - vec2(0.0, 0.5)) * 0.7 - 0.5;
    vec2 first = floor(f);
    vec2 t = f - first;
    float giants = 0.0;
    float lower = 0.0;
    float lowerHeight = 0.0;
    float upper = 0.0;
    float upperHeight = 0.0;
    for (int i = 0; i < 4; i++) {
        vec2 corner = vec2(float(i & 1), float(i >> 1));
        vec2 cell = first + corner;
        vec2 w2 = mix(1.0 - t, t, corner);
        float w = w2.x * w2.y * cumulusCellGiant(cell);
        giants += w;
        vec2 seed = cumulusShelfSeed(cell);
        if (clusterHash(seed, 71.0) >= 0.5) {
            continue;
        }
        lower += w;
        lowerHeight += w * (0.28 + 0.12 * clusterHash(seed, 72.0));
        if (clusterHash(seed, 74.0) < 0.5) {
            upper += w;
            upperHeight += w * (0.58 + 0.14 * clusterHash(seed, 73.0));
        }
    }
    if (lower <= 0.45 * giants || giants <= 0.0) {
        return 0.0;
    }
    // The giant's full height: the shelf does not ride its top up and down, so it stays level.
    float full = 150.0 * agCumulus.z * (1.0 + 0.5 * thunderStrength) * cluster.z;
    float halfDepth = 0.5 * max(0.02 * full, 24.0);
    float slab = smoothstep(0.45, 0.7, lower / giants) * (1.0 - smoothstep(0.0, 1.0, abs(above - lowerHeight / lower * full) / halfDepth));
    if (upper > 0.45 * giants) {
        slab = max(slab, smoothstep(0.45, 0.7, upper / giants)
            * (1.0 - smoothstep(0.0, 1.0, abs(above - upperHeight / upper * full) / halfDepth)));
    }
    if (slab <= 0.0) {
        return 0.0;
    }
    // The cluster where the shelf comes from: a giant, cloudy, and grown to its height.
    vec4 from = clusterAt(at, field);
    float giant = cumulusTowers(from) * smoothstep(1.5, 3.0, cumulusSize(from));
    return slab * smoothstep(0.3, 0.6, giant) * smoothstep(-0.15, -0.05, from.y) * smoothstep(0.7, 0.95, from.w)
        * (1.0 - rainStrength);
}

// A shelf's cloud where there is this much of it (cumulusShelfAt), from 0 to 0.35: thin, so the giant shows through
// it, and cut by the billows the cloud there reads (billows), so its edge is torn and it has holes, more of them
// toward its edge. Reads further apart than the billows see their average, as the cloud itself does.
float cumulusShelf(float amount, float billows, float stepSize) {
    float puffFade = smoothstep(0.25, 0.5, stepSize / cumulusFeature());
    float spread = mix(0.04, 0.15, puffFade);
    float threshold = mix(0.6, 0.44, amount);
    return 0.35 * amount * smoothstep(threshold - spread, threshold + spread, billows);
}

// What cumulusBody found on its way for the shelves (cumulusDensity): how much shelf there is at the point, the
// billows it read there (below 0: none read) and the field's region.
float cumulusShelfHere = 0.0;
float cumulusShelfBillows = -1.0;
float cumulusShelfFieldZ = 0.0;
#endif

#ifdef CUMULUS_ANVILS
// How far downwind of its giant an anvil reaches, in cluster cells (a cell is 1,280 blocks at Cumulus Size 1).
const float CUMULUS_ANVIL_REACH = 0.9;
// With Giant Form on, the reach grows with the giants' width: the keeper's lent shares (clusterLent) make a giant about
// 1.4 times as wide, and an anvil reaching 0.9 cells lay over its own giant. A real anvil trails far downwind of its
// stem.
const float CUMULUS_ANVIL_WIDE = 1.4;

// The field (cumulusField) at the point cumulusBody last read, for the anvil (cumulusCloud).
vec3 cumulusFieldHere = vec3(0.0);

// How much of an anvil's slab a height above the base is in: a flat lid at the tropopause (fading over its top
// hundredth, as a real anvil is "nearly always flattened" on top, WMO cloud atlas), and nothing below 0.9 of it, the
// lowest its ragged underside reaches (cumulusAnvil raises the underside in places). It lies under the capped heads'
// tops (1.06).
float cumulusAnvilBand(float above) {
    float h = above / cumulusTropopause();
    return (1.0 - smoothstep(0.99, 1.0, h)) * smoothstep(0.9, 0.91, h);
}

// How much anvil can be at a point, 0 to 1, before its streaks (cumulusAnvil): where a giant upwind of it, within
// CUMULUS_ANVIL_REACH, has grown to the tropopause (as a storm's top spreads out where the air above stops rising and
// the wind aloft carries the ice downwind), thinning with the reach. field is cumulusField at the point. Outside the
// slab, and at Anvils 0, nothing and no reads of the cluster map; inside it, three.
float cumulusAnvilAmount(vec3 worldPos, vec3 field) {
    if (agCloudMix2.z <= 0.0) {
        return 0.0;
    }
    float band = cumulusAnvilBand(worldPos.y - cloudAltitude());
    if (band <= 0.0) {
        return 0.0;
    }
    float tropo = cumulusTropopause();
    vec2 upwind = -normalize(clusterVelocity() + vec2(1e-4, 0.0));
    float amount = 0.0;
    float reach = CUMULUS_ANVIL_REACH * mix(1.0, CUMULUS_ANVIL_WIDE, agGiantForm);
    for (int i = 0; i < 3; i++) {
        float s = 0.5 * reach * float(i);
        vec4 from = clusterAtBlended(worldPos.xz + upwind * s * clusterCell(), field);
        float towers = cumulusTowers(from);
        float size = cumulusSize(from);
        // A giant, cloudy, whose top (at its middling height, at its full towers) would pass the tropopause. Where
        // it is drawn is how much of a giant the map puts there (giant): its top there falls from thousands of
        // blocks to none across a cell's edge, so a window on the top there would cut a hard rim.
        float tall = smoothstep(0.95, 1.05, cumulusTopFrom(1.0, from.w, size, 0.5) / tropo);
        float giant = towers * smoothstep(1.5, 3.0, size) * smoothstep(-0.3, 0.05, from.y);
        amount = max(amount, giant * tall * (1.0 - 0.6 * s / reach));
    }
    return band * amount;
}

// The anvil's cloud where there is this much of it (cumulusAnvilAmount), 0 to 0.5: at most half as dense as the body,
// denser with Anvils (agCloudMix2.z) and in thunder, and streaked along the wind by the wisps' fibres (it is ice),
// read at a tower's size so they still show on the far giants, and giving way to their average as the reads spread.
float cumulusAnvil(vec3 worldPos, vec3 field, float amount, float stepSize) {
    if (amount <= 0.0) {
        return 0.0;
    }
    float scale = 4.0 * cumulusFeature();
    CUMULUS_PRECISE vec3 q = (worldPos + vec3(cloudWind().x, 0.0, cloudWind().y)) / scale;
    float fibre = mix(cumulusFibre(q, cumulusRegion(field.z)), 0.5, smoothstep(0.25, 0.5, stepSize / scale));
    float streaks = mix(0.6, 1.0, smoothstep(0.35, 0.65, fibre));
    // The ragged underside: the slab is deepest where the anvil is thick and thins toward its edges (opaque near the
    // storm, transparent downwind), and its underside hangs lower or higher with the fibres, the top staying flat.
    float h = (worldPos.y - cloudAltitude()) / cumulusTropopause();
    float underside = 0.9 + 0.06 * (1.0 - amount) + 0.04 * (fibre - 0.5);
    float hang = smoothstep(underside, underside + 0.02, h);
    return clamp(0.5 * amount * streaks * hang * agCloudMix2.z * (1.0 + thunderStrength), 0.0, 0.5);
}
#endif

// Whether there can be no cloud at a point: above the top of the cloud there or below its base, or in air so clear
// that no billow becomes cloud (the gaps between clusters). The march leaps through such air (CLOUD_EMPTY). Where
// a shelf can be there is cloud to meet.
bool cumulusEmpty(vec3 worldPos) {
#ifdef CUMULUS_SHELVES
    vec3 field = cumulusField(worldPos.xz);
    vec4 cluster = clusterAt(worldPos.xz, field);
    if (cumulusShelfAt(worldPos, field, cluster) > 0.0) {
        return false;
    }
#ifdef CUMULUS_ANVILS
    if (cumulusAnvilAmount(worldPos, field) > 0.0) {
        return false;
    }
#endif
#else
    vec4 cluster = clusterAt(worldPos.xz, cumulusField(worldPos.xz));
#endif
    float towers = cumulusTowers(cluster);
    float h = (worldPos.y - cloudAltitude()) / cumulusTop(towers, cluster.w, cumulusSize(cluster), worldPos.xz);
    return h < 0.0 || h > 1.0 || cumulusCover(cluster, towers) < 0.08;
}

// How much cloud there is at a point of the world: 0 in clear air, 1 deep in a cloud. detail (0..1) wears the edges
// into billows. stepSize is how far apart the reads round this one are, in blocks: noise finer than that would be
// hit or missed from one read to the next (bands when turning), so each part of the shape gives way to its average
// as the reads spread past it, the wear first, then the puffs, then the towers. wisps is how much the edges fray and
// lone wisps lie in clear air (cumulusDensity gives Wisps there; the light's reads toward the sun none).
// This is the cloud's own body; cumulusCloud (below) lays the shelves over it.
float cumulusBody(vec3 worldPos, float detail, float stepSize, float wisps) {
    vec3 field = cumulusField(worldPos.xz);
    // The cluster there: x how much it grows towers, y how cloudy it is, w its top's scale.
    vec4 cluster = clusterAt(worldPos.xz, field);
    // In the mountains the morning's stable air holds the clouds back, and the afternoon's warmth builds them up.
    float mountain = clamp(agMountainRange, 0.0, 1.0);
    float building = mountain * mountainAfternoon();
    float towers = cumulusTowers(cluster);
    float size = cumulusSize(cluster);
    float vary = cumulusTopVary(worldPos.xz);
    float top = cumulusTopFrom(towers, cluster.w, size, vary);
    // How much of a giant the cloud here is (its dome, below).
    float giant = towers * smoothstep(1.5, 3.0, size);
#ifdef CUMULUS_ANVILS
    // Anvils: a giant's top stops at the tropopause (cumulusCappedTop).
    top = cumulusCappedTop(top, giant);
#endif
    float h = (worldPos.y - cloudAltitude()) / top;
#ifdef CUMULUS_SHELVES
    cumulusShelfHere = cumulusShelfAt(worldPos, field, cluster);
    cumulusShelfBillows = -1.0;
    cumulusShelfFieldZ = field.z;
#endif
#ifdef CUMULUS_ANVILS
    cumulusFieldHere = field;
#endif
    if (h < 0.0 || h > 1.0) {
        return 0.0;
    }
    // Flat bases, and the cloud drawn in as it rises: only the densest billows reach high, so the heads come out
    // rounded. Puffs keep their width most of the way up and round off over the top, so they come out wider than
    // they are deep; towers keep their width further up still.
    // The billows above the threshold span about 0.15 of the noise's range, so the dome climbs about that far.
    float dome = mix(0.02 * h + 0.16 * h * h * h, 0.3 * h * h * h, towers) + 0.5 * (1.0 - smoothstep(0.0, 0.05, h));
    // A giant's cover is so full that the towers' dome would leave it solid right up to its local top, which then
    // shows as a flat lid (and as a blade coming down when the cluster sinks away): its dome climbs past anything the
    // shapes reach, so every head rounds off at its own height below the top, the tallest lobes highest.
    dome = mix(dome, 0.12 * h + 0.5 * h * h + 0.5 * (1.0 - smoothstep(0.0, 0.05, h)), giant);
    float form = giant * agGiantForm;
    // Cloud Coverage (agAirMix.y), rain and thunder fill the sky; towers stand in cloudier air.
    float cover = cumulusCover(cluster, towers);
    float threshold = 1.0 - cover + dome;
    // Giant Form: a storm tower's stem stays broad up to its head (its updraught reaches the tropopause and spreads
    // there): by the form's share, the giant's dome (0.12h + 0.5h²) gives way to the stem's, which climbs slowly and
    // steepens only toward the top (GIANT_STEM_RISE·h + GIANT_STEM_TAPER·h³). Written as one correction sharing nothing
    // with the dome above and only where it is on, so at 0 the threshold is today's to the bit (reusing the dome's
    // terms let the driver fuse them differently).
    if (form > 0.0) {
        CUMULUS_PRECISE float stem = form * h * (GIANT_STEM_RISE - 0.12 + h * (GIANT_STEM_TAPER * h - 0.5));
        threshold += stem;
    }

    float feature = cumulusFeature();
    // A giant stands on a flat shelf: all of it condenses at one level, so its underside is a plane and the billowing
    // begins above. Over its lowest eighth its large shapes (the mass, the lobes and the towers' columns) are read at
    // the shelf's height, so the body comes straight down to the base as it is there, with no lobes bulging underneath.
    float shapeY = mix(worldPos.y, max(worldPos.y, cloudAltitude() + 0.125 * top), giant);
    vec3 p = vec3(worldPos.x, shapeY, worldPos.z) + vec3(cloudWind().x, 0.0, cloudWind().y);
    // The wind blows harder aloft: the shapes lean downwind as they rise, a block for every three or so up at Cloud
    // Speed 1, so tall heads stand ahead of their bases.
    p.xz += normalize(cloudWind() + vec2(1e-4, 0.0)) * 0.3 * agClouds.y * (shapeY - cloudAltitude());
    // A slow warp that changes with the boiling, so the shapes do not only slide. Its coordinate is precise: a
    // driver free to regroup the multiplies (the constant first) can land it a float step away, and a filtered read
    // on the edge of a weight's rounding then moves the shapes (found by CloudMarchDeviceTest; the native copy reads
    // it so too).
    CUMULUS_PRECISE vec2 warpAt = p.xz / 2048.0 + cumulusTime() * 0.0004;
    vec2 warp = texture2D(noisetex, warpAt).rg - 0.5;
    p.xz += warp * 30.0;
    // The billows and the bumps on them are read at their own height, even there: read at the shelf's too, every small
    // shape on the shelf's outline stood straight down the whole eighth (some 375 blocks on the largest giants) and
    // the giants' lower sides showed as columns.
    vec3 pb = vec3(p.x, worldPos.y, p.z);
    // The band of the sky the shapes here are read from (cumulusRegion), and the size it reads them at (Size Variety):
    // every shape's fade below measures the reads' spacing against that size, so a band of small shapes gives way to
    // its average sooner than one of large ones and neither sparkles.
    vec2 region = cumulusRegion(field.z);
    float shapeStep = stepSize / cumulusRegionScale(region);
    float puffFade = smoothstep(0.25, 0.5, shapeStep / feature);
    float towerFade = smoothstep(0.25, 0.5, shapeStep / (4.0 * feature));
    // The billows change over the cloud's height two and a half times faster than across it, so the shapes swell and
    // pull in as they rise instead of standing as one outline drawn upward.
    // Puff-sized billows everywhere; where towers grow, a column four times as wide carries them, so a tower's sides
    // bulge with billows of their own instead of rising as smooth walls.
    float billows = mix(cumulusBase(pb / feature, region), 0.5, puffFade);
#ifdef CUMULUS_SHELVES
    cumulusShelfBillows = billows;
#endif
    float base = billows;
    // A giant's body is a column sixteen billows wide, carrying the tower-sized columns as its lobes and the billows
    // on those.
    float giantFade = smoothstep(0.25, 0.5, shapeStep / (16.0 * feature));
    // Giant Form: which shapes draw a giant follows its size alone (its disc, clusterGiantDiscs), not its towers. Its
    // towers are blended toward the cells round it and fall to none across the outer part of its disc where it faces
    // puffs or clear sky; that is where its edge, the skin we see, lies. Scaled by them, the skin was drawn as half a
    // puff, the puffs' billows and a tower's shapes setting where it lay, and the sun's side lit their relief into
    // dapples 30 to 60 blocks across (report C3, "The dapples"). Its towers still give its cover and its top, so the
    // edge stays where they put it. The bumps (below) and the wear follow the size as well. Only where it is on, so at 0
    // the shapes are today's.
    float skin = towers;
    float giantShapes = giant;
    float formShapes = form;
    if (agGiantForm > 0.0) {
        float share = cumulusGiantShapes(worldPos, field, cluster) * agGiantForm;
        skin = max(towers, share);
        giantShapes = max(giant, share);
        formShapes = max(form, share);
    }
    if (skin > 0.001) {
        float column = mix(cumulusBase(p * vec3(1.0, 2.0, 1.0) / (4.0 * feature), region), 0.5, towerFade);
        float body = 0.6 * column + 0.4 * billows;
        if (giantShapes > 0.001) {
            float mass = mix(cumulusBase(p * vec3(1.0, 1.3, 1.0) / (16.0 * feature), region), 0.5, giantFade);
            // Lobes between the body and the towers on it, eight billows wide, so a giant's side is built of masses
            // of every size and not a wall with small bumps.
            float lobes = mix(cumulusBase(p * vec3(1.0, 1.6, 1.0) / (8.0 * feature) + 3.7, region), 0.5,
                              smoothstep(0.25, 0.5, shapeStep / (8.0 * feature)));
            // Giant Form: each shape's weight falls with its size as a storm tower's outline does (amplitude ∝
            // size^0.82: 1, 0.57, 0.32 and 0.10 of the mass's for the lobes, columns and billows, normalised).
            float shapes = 0.4 * mass + 0.2 * lobes + 0.25 * column + 0.15 * billows;
            if (agGiantForm > 0.0) {
                CUMULUS_PRECISE float storm = 0.5 * mass + 0.29 * lobes + 0.16 * column + 0.05 * billows;
                shapes = mix(shapes, storm, agGiantForm);
            }
            body = mix(body, shapes, giantShapes);
        }
        base = mix(billows, body, skin);
    }
    // Reads further apart than the billows see the share of the sky they cover, not single billows. The noise's spread
    // (about 0.13) is taken from the billows as they fade, so the edge widens by as much: together they stay the
    // normal curve the near reads see (about 0.14 wide), and the sky keeps the same cover at every distance instead
    // of thinning into a band where the fade is half done. Close by, where the reads are a few blocks apart and the
    // history steadies them, the edge is drawn sharp.
    float keep = 1.0 - mix(mix(puffFade, towerFade, towers), giantFade, giant);
    float spread = mix(0.03, sqrt(0.0693 - 0.0597 * keep * keep), smoothstep(2.0, 16.0, stepSize));
    // Firmer toward the top, where the rising air keeps a cloud's edge hard; the base and the flanks stay soft.
    float flank = spread;
    spread *= mix(1.0, 0.6, smoothstep(0.3, 0.8, h));
    // Giant Form, the head: a storm tower's top freezes above GIANT_HEAD_FROM of the tropopause (calvus), its edge soft
    // and its bumps gone; where its anvil spreads (cumulusAnvilAmount), fibres are laid across it (capillatus, below).
    // Its edge is GIANT_HEAD_SPREAD times its flanks', not the firm top's. Only where it is on, so at 0 it is today's.
    float head = 0.0;
#ifdef CUMULUS_ANVILS
    if (formShapes > 0.0) {
        head = formShapes * smoothstep(GIANT_HEAD_FROM, 0.95, (worldPos.y - cloudAltitude()) / cumulusTropopause());
        if (head > 0.0) {
            spread = mix(spread, GIANT_HEAD_SPREAD * flank, head);
        }
    }
#endif
    // Billows on the billows: rounded bumps half, a quarter and an eighth their size (the volume's cellular noise,
    // highest at each cell's middle and creased between), so the edges grow lobes of their own. They only move the
    // edge, so they are read only where it is within their reach; each gives way to its average as the reads spread
    // past half its size, as the wear does.
    vec4 n = vec4(0.5);
    bool read = false;
    // (A giant's small shapes rise through it at under half the pace: seen from far off, a big cloud barely stirs.)
    // Precise: a driver free to regroup the rise and the sum (differently in the native copy) lands q a float step
    // away, and a filtered read on the edge of a weight's rounding then gives the next 8-bit value (found by
    // CloudMarchDeviceTest's half-medium-thunder-base, in the wisps' fibres).
    CUMULUS_PRECISE vec3 q = (pb + vec3(0.0, 0.6, 0.0) * cumulusTime() * mix(1.0, 0.4, giant)) / feature;
    // Cloud Puffiness (agWisps.y) sets how far the bumps reach: 0.15 of the billows' range at 1, more on a giant. The
    // cellular noise seldom strays past 0.2 and 0.8, so all three together reach about 1.05 times that either way.
    // Giant Form: on a storm tower the bumps fall with their size below its columns (size^0.65, as a cumulus outline's
    // do), to 0.12 of a puff's: turrets of domes on domes, not speckle.
    float puff = 0.15 * max(agWisps.y, 0.0) * (1.0 + 0.6 * giant);
    if (formShapes > 0.0) {
        puff = 0.15 * max(agWisps.y, 0.0) * mix(1.0 + 0.6 * giant, 0.12, formShapes) * (1.0 - head);
    }
    float puffReach = 1.05 * puff;
    // Clutter on a giant (Giant Merge, agWisps.w): where its large shapes (the mass, the lobes, the columns) put the
    // point right at the edge, the small ones (the billows, the bumps on them, the wear) decide alone whether it is
    // cloud, and their reach there is many times the edge's width: the side breaks into speckle, scraps a few blocks
    // across with sky between. How much: how near the edge the large shapes put the point, against the bumps' reach
    // (1 on it, 0 a reach and more away), times how far the bumps outreach the edge's width (they are busy from twice
    // it), while the reads are close enough to see the bumps at all. There the bumps are calmed, the edge widened and
    // the wear eased, and fibres drawn along the wind are laid across it instead (below), so the scraps merge into
    // wisps streaming off the giant.
    float clutter = 0.0;
    if (giant > 0.001 && agWisps.w > 0.0 && detail > 0.0) {
        float near = 1.0 - smoothstep(0.2, 1.0, abs(base - threshold) / (spread + puffReach));
        float busy = smoothstep(1.0, 3.0, puff * (1.0 - smoothstep(0.25, 0.5, shapeStep / (0.5 * feature))) / spread);
        clutter = clamp(agWisps.w * giant * near * busy, 0.0, 1.0);
        spread *= 1.0 + clutter;
        puff *= 1.0 - 0.6 * clutter;
    }
    if (CUMULUS_BILLOW_OCTAVES > 0 && detail > 0.0 && abs(base - threshold) < spread + puffReach) {
        n = cumulusNoise(q, region);
        read = true;
        float size = 0.5;
        // (On a giant the small billows stand out more against its mass: the more small shapes on a big one, the
        // bigger it reads.)
        float amount = puff;
        float bumps = 0.0;
        for (int k = 0; k < CUMULUS_BILLOW_OCTAVES; k++) {
            float octave = k == 0 ? n.y : (k == 1 ? n.z : n.w);
            bumps += (octave - 0.5) * 2.0 * amount * (1.0 - smoothstep(0.25, 0.5, shapeStep / (size * feature)));
            size *= 0.5;
            amount *= 0.5;
        }
        base += bumps * detail;
    }
    // Wisps (only for reads with detail): frayed edges where clouds tear, the fibres moving the edge in and out as the
    // bumps do, so the frayed edge stays as soft as any other. They give way as the reads spread from a quarter to half
    // a billow apart (20 to 40 blocks at Cumulus Size 1, times the band's own size), so a far horizon does not sparkle
    // with them. They reach 0.075 of the billows' range either way at most, so they are read only where the edge is
    // within that.
    float fibreFade = 1.0 - smoothstep(0.25, 0.5, shapeStep / feature);
    // The billows half a billow upwind (on the side the clouds come from), read once for the fray and the wear.
    vec3 upwind = vec3(normalize(cloudWind() + vec2(1e-4, 0.0)), 0.0).xzy * 0.5;
    float upwindBillows = -1.0;
    // The merge's fibres where a giant is cluttered (above), as strong as Wisps 1's on a torn edge.
    float merge = clutter * fibreFade;
#ifdef CUMULUS_ANVILS
    // Giant Form, the head: where its anvil spreads, the frozen head is fibrous (capillatus), as much as the anvil there.
    if (head > 0.0) {
        merge = max(merge, formShapes * cumulusAnvilAmount(worldPos, field) * fibreFade);
    }
#endif
    float fray0 = max(wisps * fibreFade, merge);
    if (fray0 > 0.0 && abs(base - threshold) < spread + 0.075 * fray0) {
        upwindBillows = cumulusBase(p / feature + upwind, region);
        // Ragged bases (more in rain; not a giant's, which stands on a flat shelf), the sheared tops of storm towers,
        // the downwind side (where the billows upwind are denser than here), and puffs dying where a cluster thins or
        // the sky clears. The rounded heads of fair-weather puffs (mid-height, upwind side, a full cluster) are not
        // frayed at all, so they keep their shape.
        float where = max(max((1.0 - smoothstep(0.0, 0.3, h)) * (1.0 + rainStrength) * (1.0 - giant),
                              smoothstep(0.7, 0.95, h) * towers * thunderStrength),
                          max(clamp((mix(upwindBillows, 0.5, puffFade) - billows) * 8.0, 0.0, 1.0),
                              1.0 - smoothstep(-0.06, 0.03, cluster.y)));
        float fray = max(wisps * fibreFade * min(where, 1.0), merge);
        base += (cumulusFibre(q, region) - 0.5) * 0.15 * fray;
    }
    float density = smoothstep(threshold - spread, threshold + spread, base);
    // Thinned away over the top fifth of the local top, so even the densest billows round off before it instead of
    // being cut flat there.
    density *= 1.0 - smoothstep(0.8, 1.0, h);
    float lone = 0.0;
    if (wisps * fibreFade > 0.0 && density <= 0.0) {
        // Lone wisps in clear air, in sparse patches a few clouds apart (some 7000 blocks between patches at Cumulus
        // Size 1), low in the layer: up to 0.6 of a puff's top there, thickest half way up that band. Not where the
        // march leaps through air too clear for any cloud (cumulusEmpty).
        float hp = (worldPos.y - cloudAltitude()) / cumulusTopFrom(0.0, cluster.w, 1.0, vary);
        if (hp < 0.6) {
            float mask = smoothstep(0.62, 0.78, texture2D(noisetex, (worldPos.xz + cloudWind()) / (72.0 * feature)).b);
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
    float w = (1.0 - n.y) * 0.6 * (1.0 - smoothstep(0.25, 0.5, shapeStep / feature))
            + (1.0 - n.z) * 0.4 * (1.0 - smoothstep(0.12, 0.25, shapeStep / feature));
    // (A giant's base is worn little: it is a flat shelf, not a ragged underside.)
    float wear = w * 0.5 * detail * mix(mix(1.0, 0.3, h), 0.35, giantShapes);
    // Giant Form: a storm tower's flanks crisp (GIANT_WEAR), its base ragged: calmed from 0.04 to 0.1 of its height.
    // Only where it is on, so at 0 the wear is today's.
    if (formShapes > 0.0) {
        wear *= mix(1.0, GIANT_WEAR / 0.35, formShapes * smoothstep(0.04, 0.1, h));
    }
    // The side the wind blows toward wears most: there the cloud trails off in scraps, while the side it comes from
    // stays firm. Where more cloud lies upwind of a point than at it, the point is on that trailing side.
    if (upwindBillows < 0.0) {
        upwindBillows = cumulusBase(p / feature + upwind, region);
    }
    float trailing = clamp((upwindBillows - billows) * 5.0, -0.5, 1.0);
    wear = clamp(wear * (1.0 + 0.9 * trailing * (1.0 - puffFade)) * (1.0 - 0.5 * clutter), 0.0, 0.85);
    return clamp((density - wear) / (1.0 - wear), 0.0, 1.0);
}

// How much cloud there is at a point of the world (as cumulusBody, which see): the cloud's body and, across some of
// the giants, their shelves, and the anvils of those that reach the tropopause. A shelf reaches out past its giant,
// where the body has read no billows: there they are read here, at the point the body would read them, so the shelf
// is torn by one pattern inside the cloud and out.
float cumulusCloud(vec3 worldPos, float detail, float stepSize, float wisps) {
    float body = cumulusBody(worldPos, detail, stepSize, wisps);
#ifdef CUMULUS_SHELVES
    float amount = cumulusShelfHere;
    if (amount > 0.0) {
        float billows = cumulusShelfBillows;
        if (billows < 0.0) {
            float feature = cumulusFeature();
            vec3 p = worldPos + vec3(cloudWind().x, 0.0, cloudWind().y);
            p.xz += normalize(cloudWind() + vec2(1e-4, 0.0)) * 0.3 * agClouds.y * (worldPos.y - cloudAltitude());
            CUMULUS_PRECISE vec2 warpAt = p.xz / 2048.0 + cumulusTime() * 0.0004;
            vec2 warp = texture2D(noisetex, warpAt).rg - 0.5;
            p.xz += warp * 30.0;
            billows = mix(cumulusBase(p / feature, cumulusRegion(cumulusShelfFieldZ)), 0.5,
                          smoothstep(0.25, 0.5, stepSize / feature));
        }
        float shelf = cumulusShelf(amount, billows, stepSize);
        body = 1.0 - (1.0 - body) * (1.0 - shelf);
    }
#endif
#ifdef CUMULUS_ANVILS
    // The anvil, laid over as the shelves are (at Anvils 0 there is none, and the body is left bit for bit).
    float anvil = cumulusAnvil(worldPos, cumulusFieldHere, cumulusAnvilAmount(worldPos, cumulusFieldHere), stepSize);
    if (anvil > 0.0) {
        body = 1.0 - (1.0 - body) * (1.0 - anvil);
    }
#endif
    return body;
}

// The density the march's reads see: with the Wisps option's wisps (agWisps.x) where they have detail.
float cumulusDensity(vec3 worldPos, float detail, float stepSize) {
    return cumulusCloud(worldPos, detail, stepSize, agWisps.x * detail);
}

// The density the light's reads toward the sun see: the same cloud without wisps, so wisps neither shade the cloud nor
// cost the light anything; a wisp is lit as thin cloud is.
float cumulusLightDensity(vec3 worldPos, float detail, float stepSize) {
    return cumulusCloud(worldPos, detail, stepSize, 0.0);
}
#endif
