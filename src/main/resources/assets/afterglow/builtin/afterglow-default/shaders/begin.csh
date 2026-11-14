#version 430 compatibility
// Spreads coloured block light one step through the copy of the blocks around the camera (lib/blocklight.glsl), at
// the start of every frame, from last frame's light into this frame's. Each open cell takes the average of its open
// neighbours' light, a little less, plus the light it gives itself in its colour; stained glass lets through only its
// colour; a block that stops light holds none, though one that glows holds and gives its own. Light from several sources
// adds up, so colours mix where they meet. A cell the window has only just taken in, or whose section the mod has not
// written yet, starts dark. Runs in every dimension, shadow pass or not; see shaders.properties.
#define LIGHT_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/blocklight.glsl"

layout(local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
// LIGHT_SIZE / 8 each way.
#if LIGHT_RANGE == 64
const ivec3 workGroups = ivec3(8, 8, 8);
#elif LIGHT_RANGE == 96
const ivec3 workGroups = ivec3(12, 8, 12);
#elif LIGHT_RANGE == 192
const ivec3 workGroups = ivec3(24, 12, 24);
#else
const ivec3 workGroups = ivec3(16, 12, 16);
#endif

// Each work group first reads its 8x8x8 cells and the layer of cells around them, once, into shared memory: the
// block (or OUTSIDE past the window's edge, UNKNOWN where the mod has not written the section yet) and last frame's
// light. Read cell by cell instead, each cell would read its six neighbours' blocks, stamps and light again.
const uint OUTSIDE = 0x10000u;
const uint UNKNOWN = 0x20000u;
const int TILE = 10;
const int SIDES[6] = int[6](1, -1, TILE, -TILE, TILE * TILE, -TILE * TILE);
shared uint tileBlock[TILE * TILE * TILE];
shared uvec2 tileLight[TILE * TILE * TILE];
shared bool tileSecKnown[8];
shared bool centerKnown;
shared bool tileActive;

void main() {
    bool even = frameCounter % 2 == 0;
    ivec3 start = windowStart(cameraPositionInt);
    ivec3 before = windowStart(previousCameraPositionInt);
    bool sameStart = start == before;
    // A group's cells are side by side in the world too: the window starts on a section and groups are 8 aligned.
    ivec3 groupTexel = ivec3(gl_WorkGroupID) * 8;
    ivec3 groupCell = cellOf(groupTexel, start);
    ivec3 secLo = (groupCell - 1) >> 4;
    if (gl_LocalInvocationIndex < 8u) {
        int k = int(gl_LocalInvocationIndex);
        ivec3 sec = secLo + ivec3(k & 1, (k >> 1) & 1, (k >> 2) & 1);
        tileSecKnown[k] = texelFetch(sections_sampler, positiveMod(sec, LIGHT_SIZE / 16), 0).r == blockStamp(sec);
    }
    if (gl_LocalInvocationIndex == 0u) {
        ivec3 cSec = groupCell >> 4;
        centerKnown = texelFetch(sections_sampler, positiveMod(cSec, LIGHT_SIZE / 16), 0).r == blockStamp(cSec);
        tileActive = false;
    }
    barrier();
    ivec3 texel = ivec3(gl_GlobalInvocationID);
    if (!centerKnown) {
        if (even) {
            imageStore(light_b_img, texel, vec4(0.0));
        } else {
            imageStore(light_a_img, texel, vec4(0.0));
        }
        return;
    }

    // Load the 8x8x8 interior directly at gl_GlobalInvocationID (no division or wrap needed).
    ivec3 t = ivec3(gl_LocalInvocationID);
    ivec3 local = t + 1;
    int here = local.x + local.y * TILE + local.z * TILE * TILE;
    uint block = texelFetch(blocks_sampler, texel, 0).r;
    vec3 light = vec3(0.0);
    if (sameStart || cellOf(texel, before) == groupCell + t) {
        light = (even ? texelFetch(light_a_sampler, texel, 0) : texelFetch(light_b_sampler, texel, 0)).rgb;
    }
    tileBlock[here] = block;
    tileLight[here] = uvec2(packHalf2x16(light.rg), packHalf2x16(vec2(light.b, 0.0)));
    if (((block >> 8) & 0xFu) != 0u || any(greaterThan(light, vec3(0.0)))) {
        tileActive = true;
    }

    // Load the 488-cell 1-voxel halo around the 8x8x8 interior (X, Y, then Z faces).
    if (gl_LocalInvocationIndex < 488u) {
        int b = int(gl_LocalInvocationIndex);
        ivec3 p;
        if (b < 128) {
            p = ivec3((b & 1) * 9, 1 + ((b >> 1) & 7), 1 + (b >> 4));
        } else if (b < 288) {
            int r = b - 128;
            int z1 = r / 20;
            int rem = r - z1 * 20;
            bool hi = rem >= 10;
            p = ivec3(hi ? rem - 10 : rem, hi ? 9 : 0, 1 + z1);
        } else {
            int r = b - 288;
            bool hi = r >= 100;
            int rem = hi ? r - 100 : r;
            int y = rem / 10;
            p = ivec3(rem - y * 10, y, hi ? 9 : 0);
        }
        ivec3 cell = groupCell + p - 1;
        uint hBlock = OUTSIDE;
        vec3 hLight = vec3(0.0);
        if (inWindow(cell, start)) {
            hBlock = UNKNOWN;
            ivec3 sOff = (cell >> 4) - secLo;
            if (tileSecKnown[sOff.x + sOff.y * 2 + sOff.z * 4]) {
                ivec3 size = workGroups * 8;
                ivec3 at = groupTexel + p - 1;
                if (at.x < 0) at.x += size.x; else if (at.x >= size.x) at.x -= size.x;
                if (at.y < 0) at.y += size.y; else if (at.y >= size.y) at.y -= size.y;
                if (at.z < 0) at.z += size.z; else if (at.z >= size.z) at.z -= size.z;
                hBlock = texelFetch(blocks_sampler, at, 0).r;
                if (sameStart || cellOf(at, before) == cell) {
                    hLight = (even ? texelFetch(light_a_sampler, at, 0) : texelFetch(light_b_sampler, at, 0)).rgb;
                }
            }
        }
        int hIdx = p.x + p.y * TILE + p.z * TILE * TILE;
        tileBlock[hIdx] = hBlock;
        tileLight[hIdx] = uvec2(packHalf2x16(hLight.rg), packHalf2x16(vec2(hLight.b, 0.0)));
        if (any(greaterThan(hLight, vec3(0.0)))) {
            tileActive = true;
        }
    }
    barrier();

    if (!tileActive) {
        if (even) {
            imageStore(light_b_img, texel, vec4(0.0));
        } else {
            imageStore(light_a_img, texel, vec4(0.0));
        }
        return;
    }

    light = vec3(0.0);
    if (block != UNKNOWN) {
        int id = int(block & 0xFFu);
        float emission = float((block >> 8) & 0xFu) / 15.0;
        if (emission > 0.0) {
            light = lightColor(id) * emission * LIGHT_SOURCE;
        }
        if (!stopsLight(block)) {
            vec3 sum = vec3(0.0);
            float open = 0.0;
            for (int i = 0; i < 6; i++) {
                uint next = tileBlock[here + SIDES[i]];
                if (next == OUTSIDE) {
                    // Past the window's edge light leaves for good.
                    open += 1.0;
                    continue;
                }
                if (next == UNKNOWN || stopsLight(next) && ((next >> 8) & 0xFu) == 0u) {
                    // A wall sends none back. One that glows (glowstone, a sea lantern) holds just its own light and
                    // gives it to the cells beside it like any other source.
                    continue;
                }
                open += 1.0;
                uvec2 packedLight = tileLight[here + SIDES[i]];
                sum += vec3(unpackHalf2x16(packedLight.x), unpackHalf2x16(packedLight.y).x);
            }
            vec3 spread = open > 0.0 ? sum / open * LIGHT_SPREAD : vec3(0.0);
            if (isGlassId(id)) {
                spread *= mix(vec3(1.0), glassColor(id), agGlassTint);
            }
            light += spread;
        }
    }
    if (even) {
        imageStore(light_b_img, texel, vec4(light, 1.0));
    } else {
        imageStore(light_a_img, texel, vec4(light, 1.0));
    }
}
