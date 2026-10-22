#ifndef CLOUDS_BLOCKY_GLSL
#define CLOUDS_BLOCKY_GLSL
#include "/lib/clouds/common.glsl"
// Blocky clouds: the game's own cloud shapes, cells of 12 by 12 blocks clumped together, given depth and rounded at
// their corners and their top and bottom edges, so they read as Minecraft's clouds made of air and light.

// The size of a cell, in blocks: the game's own.
const float BLOCKY_CELL = 12.0;

// The noise value a cell needs to hold cloud: Cloud Coverage and rain lower it.
float blockyCover() {
    return mix(0.55, 0.35, rainStrength) - (agAirMix.y - 1.0) * 0.2;
}

// Whether a cell (in cell units, wind included) holds cloud. The noise is read at the middle of the cell's own texel,
// so each cell is wholly in or out; one tile of the noise is 256 cells.
bool blockyCell(vec2 cell) {
    return texture2D(noisetex, (cell + 0.5) / 256.0).r > blockyCover();
}

// How much cloud there is at a point of the world: 0 in clear air, 1 inside a cloud. detail (0..1) wears the faces a
// little so they do not look like plastic. stepSize is how far apart the march's reads are, in blocks: where they are
// further apart than half a cell (far rays that graze the layer), single cells would be stepped over, so the shape
// gives way to how much of the sky round the point is covered.
float blockyDensity(vec3 worldPos, float detail, float stepSize) {
    float v = (worldPos.y - cloudAltitude()) / cloudDepth();
    if (v < 0.0 || v > 1.0) {
        return 0.0;
    }
    vec2 q = (worldPos.xz + cloudWind()) / BLOCKY_CELL;
    float far = smoothstep(6.0, 12.0, stepSize);
    float spread = 0.0;
    if (far > 0.0) {
        float cover = blockyCover();
        spread = smoothstep(cover - 0.08, cover + 0.08, texture2D(noisetex, q / 256.0).r) * (1.0 - pow(abs(2.0 * v - 1.0), 3.0));
        if (far >= 1.0) {
            return spread;
        }
    }
    vec2 cell = floor(q);
    if (!blockyCell(cell)) {
        return spread * far;
    }
    vec2 p = q - cell;
    // How far the point is from each side of the cell that faces clear air (none: far away).
    float dx = min(blockyCell(cell - vec2(1.0, 0.0)) ? 1e3 : p.x, blockyCell(cell + vec2(1.0, 0.0)) ? 1e3 : 1.0 - p.x);
    float dz = min(blockyCell(cell - vec2(0.0, 1.0)) ? 1e3 : p.y, blockyCell(cell + vec2(0.0, 1.0)) ? 1e3 : 1.0 - p.y);
    // A rounded slab: the open corners rounded off, and the open faces pulled in toward the top and bottom.
    float inset = 0.35 * pow(abs(2.0 * v - 1.0), 3.0);
    float r = 0.25;
    float sd = r - length(max(vec2(r) - vec2(dx, dz), 0.0)) - inset;
    float density = smoothstep(0.0, 0.08, sd);
    if (detail > 0.0) {
        density *= 1.0 - 0.25 * detail * texture2D(noisetex, (worldPos.xz + cloudWind()) / 96.0 + worldPos.y / 64.0).g;
    }
    return mix(density, spread, far);
}
#endif
