#ifndef BLOCKSHADOWS_GLSL
#define BLOCKSHADOWS_GLSL
// Sharp shadows from block light: begin1 lists up to four light-giving cells per 8x8x8 region of the block copy
// (lib/blocklight.glsl) in light_list_img; deferred1 takes the BLOCK_SHADOWS nearest lights in the 27 regions around a
// surface and traces a ray to each through the copy, cell by cell. A block that stops light shadows; the flowing
// light gives the colour. The light's point moves about inside its block each frame and TAAU averages it, so the edges
// are soft. Defined only with BLOCK_SHADOWS above 0 and coloured light (lib/settings.glsl).
#ifdef BLOCK_SHADOWS_ON
#include "/lib/blocklight.glsl"

// A listed light: bits 28-31 its light (1-15), 20-27 its material id, 0-8 its cell inside the region (x, y, z).
uint blockLightEntry(ivec3 local, uint emission, uint id) {
    return (emission << 28) | (id << 20) | uint(local.x) | (uint(local.y) << 3) | (uint(local.z) << 6);
}

#ifndef LIGHT_WRITER
uniform usampler3D light_list_sampler;

// Furthest a sharp shadow is traced, in blocks: past it a light's own reach is nearly spent.
const float BLOCK_SHADOW_REACH = 14.0;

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
    // The BLOCK_SHADOWS strongest lights of the 27 regions around, as cells, and what each gives here.
    vec3 chosen[BLOCK_SHADOWS];
    float chosenWeight[BLOCK_SHADOWS];
    for (int k = 0; k < BLOCK_SHADOWS; k++) {
        chosen[k] = vec3(0.0);
        chosenWeight[k] = 0.0;
    }
    ivec3 region = here >> 3;
    for (int r = 0; r < 27; r++) {
        ivec3 offset = ivec3(r % 3, (r / 3) % 3, r / 9) - 1;
        ivec3 origin = (region + offset) * 8;
        if (!inWindow(origin, start)) {
            continue;
        }
        uvec4 list = texelFetch(light_list_sampler, positiveMod(region + offset, LIGHT_SIZE / 8), 0);
        for (int j = 0; j < 4; j++) {
            uint entry = list[j];
            if (entry == 0u) {
                break;
            }
            ivec3 cell = origin + ivec3(int(entry & 7u), int((entry >> 3) & 7u), int((entry >> 6) & 7u));
            float d = distance(vec3(cell) + 0.5, p);
            if (d > BLOCK_SHADOW_REACH) {
                continue;
            }
            float w = max(float(entry >> 28) / 15.0 - d / 15.0, 0.0);
            // Keep the strongest: replace the weakest chosen if this one beats it.
            int weakest = 0;
            for (int k = 1; k < BLOCK_SHADOWS; k++) {
                if (chosenWeight[k] < chosenWeight[weakest]) {
                    weakest = k;
                }
            }
            if (w > chosenWeight[weakest]) {
                chosen[weakest] = vec3(cell);
                chosenWeight[weakest] = w;
            }
        }
    }
    for (int k = 0; k < BLOCK_SHADOWS; k++) {
        // A light weaker than one already seen cannot change the answer.
        if (chosenWeight[k] <= direct) {
            continue;
        }
        reach = max(reach, chosenWeight[k]);
        // A point in the middle part of the light's block, moved each frame for a soft edge.
        vec3 wobble = fract(vec3(jitter, jitter * 7.13, jitter * 3.71) + float(k) * 0.37) - 0.5;
        if (traceBlockLight(p, chosen[k] + 0.5 + wobble * 0.5) > 0.0) {
            direct = chosenWeight[k];
        }
    }
}
#endif
#endif
#endif
