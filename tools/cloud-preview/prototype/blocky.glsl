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


// PROTOTYPE. The shape as a signed distance, in blocks: positive inside, negative outside (no closer than -6).
// exitT: how far along dirXZ (blocks of ray per block, horizontal part of the unit ray) the read's dual-grid patch
// ends, so a march can never step past cloud it has not looked at. core: 0 at the rim, 1 in the heart.
float blockySD(vec3 worldPos, vec3 dir, out float exitT, out float core) {
    float depth = cloudDepth();
    float y = worldPos.y - cloudAltitude();
    vec2 q = (worldPos.xz + cloudWind()) / BLOCKY_CELL - 0.5;
    vec2 bCell = floor(q);
    vec2 bf = q - bCell;
    // Distance along the ray to the patch's border.
    vec2 inv = 1.0 / (abs(dir.xz) + 1e-6);
    vec2 toBorder = mix(bf, 1.0 - bf, step(0.0, dir.xz)) * BLOCKY_CELL * inv;
    exitT = min(toBorder.x, toBorder.y) + 0.05;
    core = 0.0;
    float cover = blockyCover();
    float n00 = blockySample(bCell);
    float n10 = blockySample(bCell + vec2(1.0, 0.0));
    float n01 = blockySample(bCell + vec2(0.0, 1.0));
    float n11 = blockySample(bCell + vec2(1.0, 1.0));
    float b00 = float(n00 > cover), b10 = float(n10 > cover), b01 = float(n01 > cover), b11 = float(n11 > cover);
    if (b00 + b10 + b01 + b11 < 0.5) {
        return -6.0;
    }
    float dEdge = blockyDualDist(bf - 0.5, 0.18, b00, b10, b01, b11);
    vec2 uWide = smoothstep(0.0, 1.0, bf);
    float nSmooth = mix(mix(n00, n10, uWide.x), mix(n01, n11, uWide.x), uWide.y);
    float top = mix(0.84, 1.0, smoothstep(cover, cover + 0.22, nSmooth)) * depth;
    float dVert = min(y, top - y);
    core = smoothstep(0.0, 0.38, dEdge) * (0.45 + 0.55 * smoothstep(cover, cover + 0.18, nSmooth));
    return blockyCorner(vec2(dEdge * BLOCKY_CELL, dVert), 0.18 * BLOCKY_CELL);
}

// The density the march's CLOUD_DENSITY asks for, kept for the light's reads toward the sun: the shape softened over
// the spacing of the reads, so a read never sees a hard edge it would copy into the shading as a stripe.
float blockyDensity(vec3 worldPos, float detail, float stepSize) {
    float exitT, core;
    float sd = blockySD(worldPos, vec3(1.0, 0.0, 0.0), exitT, core);
    float w = max(0.5 * stepSize, 0.5);
    return smoothstep(-w, w, sd) * mix(0.25, 1.0, core);
}
#endif
