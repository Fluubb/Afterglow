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

// The noise value at the middle of a cell's own texel, so each cell is wholly in or out; one tile of the noise is 256
// cells.
float blockySample(vec2 cell) {
    return texture2D(noisetex, (cell + 0.5) / 256.0).r;
}

// Whether a cell (in cell units, wind included) holds cloud.
bool blockyCell(vec2 cell) {
    return blockySample(cell) > blockyCover();
}

// Signed distance from d (in -0.5..0.5 around a four-cell vertex, oriented into a quadrant) to that quadrant with its
// corner at (0, 0) rounded by radius r.
float blockyCorner(vec2 d, float r) {
    return r - length(max(vec2(r) - d, 0.0)) + max(min(d.x, d.y) - r, 0.0);
}

// Exact 2D Euclidean signed distance (in -0.5..0.5 of a cell) to the cloud cells meeting at a dual-grid vertex
// (p in -0.5..0.5), with both outer (convex) and inner (concave) corners rounded by radius r.
float blockyDualDist(vec2 p, float r, float b00, float b10, float b01, float b11) {
    float sum = b00 + b10 + b01 + b11;
    if (sum <= 0.5) {
        return -0.5;
    }
    if (sum >= 3.5) {
        return 0.5;
    }
    if (abs(sum - 1.0) < 0.1) {
        vec2 s = vec2(b10 + b11 - b00 - b01, b01 + b11 - b00 - b10);
        return max(blockyCorner(p * s, r), -0.5);
    }
    if (abs(sum - 3.0) < 0.1) {
        vec2 s = vec2(b00 + b01 - b10 - b11, b00 + b10 - b01 - b11);
        return min(-blockyCorner(p * s, r), 0.5);
    }
    if (abs(b00 - b01) < 0.1 && abs(b10 - b11) < 0.1) {
        return (b10 - b00) * p.x;
    }
    if (abs(b00 - b10) < 0.1 && abs(b01 - b11) < 0.1) {
        return (b01 - b00) * p.y;
    }
    vec2 s = b11 > 0.5 ? vec2(1.0, 1.0) : vec2(1.0, -1.0);
    return max(max(blockyCorner(p * s, r), blockyCorner(-p * s, r)), -0.5);
}

// A 3D block slab with horizontal inward distance dEdge and vertical inward distance dVert, its vertical side walls
// rounded into its top and bottom faces over a radius of bevel.
float blockySlab(float dEdge, float dVert, float bevel) {
    return blockyCorner(vec2(dEdge, dVert), bevel);
}

// How much cloud there is at a point of the world: 0 in clear air, 1 deep in a cloud. Each cloud is built of 12-by-12
// block cells on the dual cell grid so both outer (convex) and inner (concave) corners round with a constant Euclidean
// radius, rising gently higher over the heart of larger clouds; the outer bevels stay optically thinner so sunlight
// rims the steps while the thick core casts a deep shaded belly. stepSize is how far apart the march's reads are, in
// blocks: where far grazing rays step wider than a cell, the cells soften along the grid axes.
float blockyDensity(vec3 worldPos, float detail, float stepSize) {
    float depth = cloudDepth();
    float v = (worldPos.y - cloudAltitude()) / depth;
    float vPad = (1.0 - detail) * stepSize / depth;
    if (v < 0.0 || v > 1.0 + vPad) {
        return 0.0;
    }
    vec2 q = (worldPos.xz + cloudWind()) / BLOCKY_CELL;
    float cover = blockyCover();
    float far = smoothstep(18.0, 42.0, stepSize);
    float spread = 0.0;
    if (far > 0.0) {
        vec2 qb = q - 0.5;
        vec2 bCell = floor(qb);
        vec2 bf = qb - bCell;
        float w = clamp(stepSize / 48.0, 0.12, 0.48);
        vec2 sq = bCell + smoothstep(0.5 - w, 0.5 + w, bf) + 0.5;
        float vShape = smoothstep(0.0, 0.18, v) * (1.0 - smoothstep(0.78, 1.0 + vPad, v));
        spread = smoothstep(cover - 0.01, cover + 0.10, texture2D(noisetex, sq / 256.0).r) * vShape * 0.85;
        if (far >= 1.0) {
            return spread;
        }
    }
    // Dual grid: the four corners of bCell + (0..1, 0..1) are the centres of the four cells meeting at bf = (0.5, 0.5),
    // so both outer and inner corners round with an exact circular arc inside the patch with no seam across borders.
    vec2 qb = q - 0.5;
    vec2 bCell = floor(qb);
    vec2 bf = qb - bCell;
    float n00 = blockySample(bCell);
    if (n00 < cover - 0.18 && far <= 0.0) {
        return 0.0;
    }
    float n10 = blockySample(bCell + vec2(1.0, 0.0));
    float n01 = blockySample(bCell + vec2(0.0, 1.0));
    float n11 = blockySample(bCell + vec2(1.0, 1.0));
    float b00 = float(n00 > cover);
    float b10 = float(n10 > cover);
    float b01 = float(n01 > cover);
    float b11 = float(n11 > cover);
    float dEdge = blockyDualDist(bf - 0.5, 0.18, b00, b10, b01, b11);
    if (dEdge <= 0.0) {
        return spread * far;
    }
    vec2 uWide = smoothstep(0.0, 1.0, bf);
    float nSmooth = mix(mix(n00, n10, uWide.x), mix(n01, n11, uWide.x), uWide.y);

    // Unified 3D block slab: flat base, vertical side walls, rounded 3D edges, and a gently crowned top over the
    // thicker interior of multi-cell clouds. Shadow reads (detail == 0) box-filter the top across their step vPad.
    float top = mix(0.84, 1.0, smoothstep(cover, cover + 0.22, nSmooth));
    float dVert = min(v, max(top - v, 0.0) * 0.75 + vPad);
    float sd = blockySlab(dEdge, dVert, 0.18);
    if (sd <= 0.0) {
        return spread * far;
    }
    // Crisp, solid block silhouette on view rays; optically thinner outer rim on sun reads so the bevelled steps glow
    // with sunlight while the thick core casts a deep shaded belly.
    float edgeWidth = mix(0.045, 0.09, smoothstep(4.0, 20.0, stepSize));
    float edge = smoothstep(0.0, edgeWidth, sd);
    if (vPad > 0.0) {
        edge *= clamp((top + vPad - v) / max(vPad, 0.10), 0.0, 1.0);
    }
    float horizCore = smoothstep(0.0, 0.38, dEdge) * (0.45 + 0.55 * smoothstep(cover, cover + 0.18, nSmooth));
    float rimFloor = mix(0.25, 0.72, detail);
    float density = edge * mix(rimFloor, 1.0, horizCore);
    if (detail > 0.0) {
        density *= 1.0 - 0.12 * detail * horizCore * texture2D(noisetex, (worldPos.xz + cloudWind()) / 96.0 + worldPos.y / 64.0).g;
    }
    return mix(density, spread, far);
}
#endif
