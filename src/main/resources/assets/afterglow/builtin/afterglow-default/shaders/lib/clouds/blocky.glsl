#ifndef CLOUDS_BLOCKY_GLSL
#define CLOUDS_BLOCKY_GLSL
#include "/lib/clouds/common.glsl"
#include "/lib/weather.glsl"
// Blocky clouds: the game's own cloud shapes, cells of 12 by 12 blocks clumped together, given depth and rounded at
// their corners and their top and bottom edges, so they read as Minecraft's clouds made of air and light. The shape
// is a signed distance (blockyShape), which lib/clouds/blockymarch.glsl follows to the clouds' surface.

// The size of a cell, in blocks: the game's own.
const float BLOCKY_CELL = 12.0;

// The noise value a cell needs to hold cloud at a place of the world (x/z): Cloud Coverage and rain lower it, and
// while the weather changes the front moves it (lib/weather.glsl).
float blockyCover(vec2 worldXZ) {
    return mix(0.55, 0.35, rainStrength) - (agAirMix.y * weatherFrontCover(worldXZ - cameraPosition.xz) - 1.0) * 0.2;
}

// The noise value at the middle of a cell's own texel, so each cell is wholly in or out; one tile of the noise is 256
// cells.
float blockySample(vec2 cell) {
    return texture2D(noisetex, (cell + 0.5) / 256.0).r;
}

// Whether a cell (in cell units, wind included) holds cloud.
bool blockyCell(vec2 cell) {
    return blockySample(cell) > blockyCover((cell + 0.5) * BLOCKY_CELL - cloudWind());
}

// Signed distance from d (in -0.5..0.5 around a four-cell vertex, oriented into a quadrant) to that quadrant with its
// corner at (0, 0) rounded by radius r.
float blockyCorner(vec2 d, float r) {
    return r - length(max(vec2(r) - d, 0.0)) + max(min(d.x, d.y) - r, 0.0);
}

#ifndef CLOUDS_NO_MARCH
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

// How far the top and bottom edges of a cloud are rounded, in blocks: wide enough that the rim shows from below, where
// its tone climbing toward the top outlines each cloud.
const float BLOCKY_BEVEL = 3.5;

// The shape as a signed distance, in blocks: positive inside a cloud, negative outside (never below -6). Each cloud is
// built of 12-by-12 block cells on the dual cell grid, so both outer (convex) and inner (concave) corners round with
// an exact circular arc, with a flat base, upright sides rounded into the base and the top, and a top that rises
// gently over the heart of larger clouds. exitT: how far along the ray dir (a unit vector) the dual-grid patch the
// point is in ends, so a march that goes no farther than that never steps past a cloud it has not looked at.
float blockyShape(vec3 worldPos, vec3 dir, out float exitT) {
    float y = worldPos.y - cloudAltitude();
    vec2 q = (worldPos.xz + cloudWind()) / BLOCKY_CELL - 0.5;
    vec2 bCell = floor(q);
    vec2 bf = q - bCell;
    vec2 toBorder = mix(bf, 1.0 - bf, step(0.0, dir.xz)) * BLOCKY_CELL / (abs(dir.xz) + 1e-6);
    exitT = min(toBorder.x, toBorder.y) + 0.05;
    float cover = blockyCover(worldPos.xz);
    // Dual grid: the four corners of bCell + (0..1, 0..1) are the centres of the four cells meeting at bf = (0.5, 0.5).
#if __VERSION__ >= 400
    vec4 g = textureGather(noisetex, (bCell + 1.0) / 256.0, 0);
    float n00 = g.w;
    float n10 = g.z;
    float n01 = g.x;
    float n11 = g.y;
#else
    float n00 = blockySample(bCell);
    float n10 = blockySample(bCell + vec2(1.0, 0.0));
    float n01 = blockySample(bCell + vec2(0.0, 1.0));
    float n11 = blockySample(bCell + vec2(1.0, 1.0));
#endif
    float b00 = float(n00 > cover);
    float b10 = float(n10 > cover);
    float b01 = float(n01 > cover);
    float b11 = float(n11 > cover);
    if (b00 + b10 + b01 + b11 < 0.5) {
        return -6.0;
    }
    float dEdge = blockyDualDist(bf - 0.5, 0.18, b00, b10, b01, b11);
    vec2 uWide = smoothstep(0.0, 1.0, bf);
    float nSmooth = mix(mix(n00, n10, uWide.x), mix(n01, n11, uWide.x), uWide.y);
    float top = mix(0.84, 1.0, smoothstep(cover, cover + 0.22, nSmooth)) * cloudDepth();
    return blockyCorner(vec2(dEdge * BLOCKY_CELL, min(y, top - y)), BLOCKY_BEVEL);
}
#endif

// How much of the sky the cells round a point cover, 0 to 1: one smooth read of the noise, for reads too far apart to
// see single cells.
float blockyShare(vec2 worldXZ) {
    float cover = blockyCover(worldXZ);
    return smoothstep(cover - 0.01, cover + 0.10, texture2D(noisetex, (worldXZ + cloudWind()) / BLOCKY_CELL / 256.0).r);
}

#ifndef CLOUDS_NO_MARCH
// How much cloud there is at a point of the world, 0 in clear air and 1 in a cloud, for reads stepSize blocks apart:
// the reads toward the sun (lib/clouds/march.glsl) and the clouds seen in water. The shape is softened over the
// spacing of the reads, so a read never meets a hard edge it would copy into the shading as a stripe; reads farther
// apart than two cells see the share of the sky the cells cover instead.
float blockyDensity(vec3 worldPos, float detail, float stepSize) {
    float coarse = smoothstep(12.0, 24.0, stepSize);
    float density = 0.0;
    if (coarse < 1.0) {
        float exitT;
        float w = max(0.5 * stepSize, 0.5);
        density = smoothstep(-w, w, blockyShape(worldPos, vec3(1.0, 0.0, 0.0), exitT));
    }
    if (coarse > 0.0) {
        float v = (worldPos.y - cloudAltitude()) / cloudDepth();
        density = mix(density, blockyShare(worldPos.xz) * step(0.0, v) * step(v, 1.0) * 0.85, coarse);
    }
    return density;
}
#endif
#endif
