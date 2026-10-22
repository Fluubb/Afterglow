#ifndef BLOCKSHADOWS_GLSL
#define BLOCKSHADOWS_GLSL
// Sharp shadows from block light: begin1 lists up to four light-giving cells per 8x8x8 region of the block copy
// (lib/blocklight.glsl) in light_list_img; deferred1 takes the BLOCK_SHADOWS nearest lights in the 27 regions around a
// surface and traces a ray to each through the copy, cell by cell. A block that stops light shadows; stained glass
// colours what passes. The light's point moves about inside its block each frame and TAAU averages it, so the edges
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

// How much of the light from a light's cell reaches a point, and in what colour: 0 where a block stands between
// them, glass's colour where glass does. from and to are in world cells, continuous.
float traceBlockLight(vec3 from, vec3 to, out vec3 tint) {
    tint = vec3(1.0);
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
        if (cell == goal) {
            return 1.0;
        }
        if (!inWindow(cell, start) || !cellKnown(cell)) {
            return 1.0;
        }
        uint block = blockAt(cell);
        if (stopsLight(block)) {
            return 0.0;
        }
        int id = int(block & 0xFFu);
        if (isGlassId(id)) {
            tint *= mix(vec3(1.0), glassColor(id), agGlassTint);
        }
    }
    return 1.0;
}

// The block light at a surface as the nearest lights see it, against what it would be with nothing in the way:
// visible is that share (0 in full shadow from all of them, 1 in none), and tint the colour glass gave the light
// that did arrive. playerPos and worldNormal as in lightAt; jitter in 0..1, new each frame and pixel.
void blockShadow(vec3 playerPos, vec3 worldNormal, float jitter, out float visible, out vec3 tint) {
    visible = 1.0;
    tint = vec3(1.0);
    vec3 cameraFract = cameraPosition - vec3(cameraPositionInt);
    vec3 p = playerPos + cameraFract + vec3(cameraPositionInt) + worldNormal * 0.05;
    ivec3 here = ivec3(floor(p));
    ivec3 start = windowStart(cameraPositionInt);
    if (!inWindow(here, start)) {
        return;
    }
    // The nearest BLOCK_SHADOWS lights of the 27 regions around, by distance, as cell + light in a vec4.
    vec4 chosen[BLOCK_SHADOWS];
    float chosenWeight[BLOCK_SHADOWS];
    for (int k = 0; k < BLOCK_SHADOWS; k++) {
        chosen[k] = vec4(0.0);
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
            float level = float(entry >> 28) / 15.0;
            float d = distance(vec3(cell) + 0.5, p);
            if (d > BLOCK_SHADOW_REACH) {
                continue;
            }
            // What the light gives here with nothing in the way, as the game's own light falls off.
            float w = level * max(1.0 - d / 15.0, 0.0);
            // Keep the strongest: replace the weakest chosen if this one beats it.
            int weakest = 0;
            for (int k = 1; k < BLOCK_SHADOWS; k++) {
                if (chosenWeight[k] < chosenWeight[weakest]) {
                    weakest = k;
                }
            }
            if (w > chosenWeight[weakest]) {
                chosen[weakest] = vec4(vec3(cell), level);
                chosenWeight[weakest] = w;
            }
        }
    }
    float total = 0.0;
    float arrived = 0.0;
    vec3 colour = vec3(0.0);
    for (int k = 0; k < BLOCK_SHADOWS; k++) {
        if (chosenWeight[k] <= 0.0) {
            continue;
        }
        // A point in the middle part of the light's block, moved each frame for a soft edge.
        vec3 wobble = fract(vec3(jitter, jitter * 7.13, jitter * 3.71) + float(k) * 0.37) - 0.5;
        vec3 target = chosen[k].xyz + 0.5 + wobble * 0.5;
        vec3 through;
        float seen = traceBlockLight(p, target, through);
        total += chosenWeight[k];
        arrived += chosenWeight[k] * seen;
        colour += chosenWeight[k] * seen * through;
    }
    if (total > 0.0) {
        visible = arrived / total;
        tint = arrived > 0.0 ? colour / arrived : vec3(1.0);
    }
}
#endif
#endif
#endif
