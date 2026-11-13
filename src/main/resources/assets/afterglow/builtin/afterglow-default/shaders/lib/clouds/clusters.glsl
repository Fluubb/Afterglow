#ifndef CLOUDS_CLUSTERS_GLSL
#define CLOUDS_CLUSTERS_GLSL
#include "/lib/clouds/common.glsl"
// Cumulus clusters: the clouds as things in the world with a life. The sky is cut into cells that drift with the
// wind, each holding at most one cluster: a group of puffs or of towers that builds, holds, then sinks and fades,
// after which the cell waits a while and may grow another. Where and when a cluster is born is decided once, at its
// birth, by rules that know how far from the player the cell is then, the time of day, the biome and the options;
// after that its life plays out on its own, so travelling toward a cloud, round it or away from it changes nothing
// about it.
//
// The cells round the camera (CLUSTER_SIZE each way) are kept in pack images that are never cleared; shadowcomp8
// updates them once a frame (CLOUD_CLUSTERS: only where the pack's images and the shadow pass exist).
//   cloud_cluster_img       r the cloud time the cluster was born (for an empty cell: when it next tries a birth),
//                           g its life in seconds (0: the cell is empty), b the cloud time the cell was last
//                           updated, a a stamp saying which cell the texel holds.
//   cloud_cluster_kind_img  r how much it grows towers (0 puffs, 1 towers), g how cloudy it is at its fullest (0..1),
//                           b its size (1: today's; larger for giants, carried here and not drawn yet), a how far
//                           its top reaches at its fullest (below 1: flatter).
// Both wrap: a cell lives at the texel its number gives modulo CLUSTER_SIZE, so it stays in the same texel while the
// camera moves (as lib/eased.glsl's columns do).
//   cloud_cluster_now_img   what each cell is at this moment, for drawing: r towers, g how cloudy (0..1), b size,
//                           a the top's scale. Laid out in the window's own order (texel = cell - clusterBase()), so
//                           one filtered read blends neighbouring cells; rewritten every frame.

const float CLUSTER_SIZE = 64.0;

// How wide a cell is, in blocks: a few tower-widths, scaled by Cumulus Size (agCumulus.x).
float clusterCell() {
    return 1280.0 * agCumulus.x;
}

// Where a world point (xz) lies among the cells, in cells: they drift with the wind.
vec2 clusterCellAt(vec2 xz) {
    return (xz + cloudWind()) / clusterCell();
}

// The first cell (lowest x and z) of the window kept round the camera.
vec2 clusterBase() {
    return floor(clusterCellAt(cameraPosition.xz)) - CLUSTER_SIZE * 0.5;
}

// The texel a cell lives in, in the images that wrap.
ivec2 clusterTexel(vec2 cell) {
    return ivec2(mod(cell, CLUSTER_SIZE));
}

// Which cell a texel holds, as a whole number of 1 or more (exact in a float): the cell's tile of CLUSTER_SIZE cells,
// modulo 32 each way, and Cumulus Size, which sets how wide the cells are. 0, which a new image holds, is no cell.
float clusterStamp(vec2 cell) {
    vec2 tile = mod(floor(cell / CLUSTER_SIZE), 32.0);
    return 1.0 + tile.x + 32.0 * tile.y + 1024.0 * floor(agCumulus.x * 4.0 + 0.5);
}

// A hash of a cell and a number, 0..1: different for every cell and salt.
float clusterHash(vec2 cell, float salt) {
    vec3 p = fract(vec3(mod(cell, 1024.0), mod(salt, 4096.0)) * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

// The middle of a cell in the world now (xz).
vec2 clusterCentre(vec2 cell) {
    return (cell + 0.5) * clusterCell() - cloudWind();
}

// A cluster's growth at an age (seconds) of a life: it builds over the first quarter, holds, and decays over the
// last three tenths. x: how much of its cloud is there (0..1); y: its top's scale, rising as it builds and sinking
// as it decays.
vec2 clusterEnvelope(float age, float life) {
    float up = smoothstep(0.0, 0.25 * life, age);
    float down = 1.0 - smoothstep(0.7 * life, life, age);
    return vec2(up * down, mix(0.5, 1.0, up) * mix(0.6, 1.0, down));
}

// Whether a cell grows a cluster at a try (now, in cloud seconds; salt tells one try from another), and which: life
// 0 for none, else how long it lives in seconds; kind as cloud_cluster_kind_img holds it.
void clusterBirth(vec2 cell, float now, float salt, out float life, out vec4 kind) {
    life = 0.0;
    kind = vec4(0.0, 0.0, 1.0, 1.0);
    // Cloud Coverage (agAirMix.y) sets how many tries succeed.
    float chance = clamp(0.55 * agAirMix.y, 0.0, 1.0);
    if (clusterHash(cell, salt) >= chance) {
        return;
    }
    // Tower Amount (agCumulus.y): the share of clusters that grow towers.
    bool towers = clusterHash(cell, salt + 1.7) < 0.33 * agCumulus.y;
    float h = clusterHash(cell, salt + 3.1);
    // Towers live eight to fifteen minutes, puffs four to eight.
    life = towers ? mix(480.0, 900.0, h) : mix(240.0, 480.0, h);
    kind = vec4(towers ? 1.0 : 0.0, mix(0.5, 1.0, clusterHash(cell, salt + 5.3)), 1.0, 1.0);
}

#ifdef CLUSTER_WRITER
uniform image2D cloud_cluster_img;
uniform image2D cloud_cluster_kind_img;
uniform image2D cloud_cluster_now_img;
#endif
#endif
