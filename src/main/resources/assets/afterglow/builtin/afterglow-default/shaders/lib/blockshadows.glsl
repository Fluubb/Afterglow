#ifndef BLOCKSHADOWS_GLSL
#define BLOCKSHADOWS_GLSL
// Sharp shadows from block light: begin1 lists up to four light-giving cells per 8x8x8 region of the block copy
// (lib/blocklight.glsl) in light_list_img; begin2 gathers for each region the four lights that can shine most strongly
// inside it, from its own list and the 26 around, into light_near_img; deferred1 takes the BLOCK_SHADOWS strongest
// of a surface's region and traces a ray to each through the copy, cell by cell. A block that stops light shadows;
// the flowing light gives the colour. The light's point moves about inside its block each frame and TAAU averages it,
// so the edges are soft. Defined only with BLOCK_SHADOWS above 0 and coloured light (lib/settings.glsl).
#ifdef BLOCK_SHADOWS_ON
#include "/lib/blocklight.glsl"

// A listed light: bits 28-31 its light (1-15), 20-27 its material id, 0-8 its cell inside the region (x, y, z).
uint blockLightEntry(ivec3 local, uint emission, uint id) {
    return (emission << 28) | (id << 20) | uint(local.x) | (uint(local.y) << 3) | (uint(local.z) << 6);
}

// A gathered light: bits 28-31 its light (1-15), 0-14 its cell from the region's first, -8 to 15 on each axis, plus 8.
uint nearLightEntry(ivec3 local, uint emission) {
    uvec3 u = uvec3(local + 8);
    return (emission << 28) | u.x | (u.y << 5) | (u.z << 10);
}

#ifndef LIGHT_WRITER
uniform usampler3D light_near_sampler;

// Whether a light's cell is seen from a point, through the copy cell by cell: 0 where a block that stops light stands
// between them, 1 otherwise (glass too: the flowing light gives it its colour). from and to are in world cells,
// continuous. Cells are read without checking their section's stamp: a section not written yet shows for a frame or
// two at most, and the check would double the reads.
float traceBlockLight(vec3 from, vec3 to) {
    vec3 dir = to - from;
    float len = length(dir);
    dir /= max(len, 1e-4);
    ivec3 cell = ivec3(floor(from));
    ivec3 goal = ivec3(floor(to));
    ivec3 stepDir = ivec3(sign(dir));
    vec3 delta = abs(1.0 / max(abs(dir), vec3(1e-5)));
    vec3 next = (vec3(cell) + max(vec3(stepDir), vec3(0.0)) - from) / dir;
    next = mix(next, vec3(1e9), lessThan(abs(dir), vec3(1e-5)));
    ivec3 start = windowStart(cameraPositionInt);
    for (int i = 0; i < 48; i++) {
        if (cell == goal) {
            return 1.0;
        }
        if (next.x < next.y && next.x < next.z) {
            cell.x += stepDir.x;
            next.x += delta.x;
        } else if (next.y < next.z) {
            cell.y += stepDir.y;
            next.y += delta.y;
        } else {
            cell.z += stepDir.z;
            next.z += delta.z;
        }
        if (cell == goal || !inWindow(cell, start)) {
            return 1.0;
        }
        if (stopsLight(blockAt(cell))) {
            return 0.0;
        }
    }
    return 1.0;
}

// The placed block light at a surface as the nearest lights see it, in the game's light levels (0-1): reach is what
// the strongest of them would give with nothing in the way, direct what the strongest one seen from here gives (a
// light loses a level a block, as the game's own light does). playerPos and worldNormal as in lightAt; jitter in
// 0..1, new each frame and pixel.
void blockShadow(vec3 playerPos, vec3 worldNormal, float jitter, out float direct, out float reach) {
    direct = 0.0;
    reach = 0.0;
    vec3 cameraFract = cameraPosition - vec3(cameraPositionInt);
    vec3 p = playerPos + cameraFract + vec3(cameraPositionInt) + worldNormal * 0.05;
    ivec3 here = ivec3(floor(p));
    ivec3 start = windowStart(cameraPositionInt);
    if (!inWindow(here, start)) {
        return;
    }
    // The region's gathered lights, with what each gives here.
    ivec3 region = here >> 3;
    uvec4 near = texelFetch(light_near_sampler, positiveMod(region, LIGHT_SIZE / 8), 0);
    vec3 cells[4];
    float weights[4];
    for (int j = 0; j < 4; j++) {
        uint entry = near[j];
        cells[j] = vec3(region * 8 + ivec3(int(entry & 31u), int((entry >> 5) & 31u), int((entry >> 10) & 31u)) - 8);
        weights[j] = entry == 0u ? 0.0 : max(float(entry >> 28) / 15.0 - distance(cells[j] + 0.5, p) / 15.0, 0.0);
    }
    // The strongest first: once one is seen, a weaker one cannot change the answer.
    for (int k = 0; k < BLOCK_SHADOWS; k++) {
        int strongest = 0;
        for (int j = 1; j < 4; j++) {
            if (weights[j] > weights[strongest]) {
                strongest = j;
            }
        }
        float w = weights[strongest];
        if (w <= 0.0) {
            break;
        }
        weights[strongest] = 0.0;
        reach = max(reach, w);
        // A point in the middle part of the light's block, moved each frame for a soft edge.
        vec3 wobble = fract(vec3(jitter, jitter * 7.13, jitter * 3.71) + float(k) * 0.37) - 0.5;
        if (traceBlockLight(p, cells[strongest] + 0.5 + wobble * 0.5) > 0.0) {
            direct = w;
            break;
        }
    }
}
#endif
#endif
#endif
