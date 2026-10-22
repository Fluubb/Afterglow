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
shared vec3 tileLight[TILE * TILE * TILE];

void main() {
    bool even = frameCounter % 2 == 0;
    ivec3 start = windowStart(cameraPositionInt);
    ivec3 before = windowStart(previousCameraPositionInt);
    // A group's cells are side by side in the world too: the window starts on a section and groups are 8 aligned.
    ivec3 groupCell = cellOf(ivec3(gl_WorkGroupID) * 8, start);
    for (int i = int(gl_LocalInvocationIndex); i < TILE * TILE * TILE; i += 512) {
        ivec3 cell = groupCell + ivec3(i % TILE, (i / TILE) % TILE, i / (TILE * TILE)) - 1;
        uint block = OUTSIDE;
        vec3 light = vec3(0.0);
        if (inWindow(cell, start)) {
            block = UNKNOWN;
            if (cellKnown(cell)) {
                block = blockAt(cell);
                // Last frame's light for that cell, if last frame's window held it.
                ivec3 at = texelOf(cell);
                if (cellOf(at, before) == cell) {
                    light = (even ? imageLoad(light_a_img, at) : imageLoad(light_b_img, at)).rgb;
                }
            }
        }
        tileBlock[i] = block;
        tileLight[i] = light;
    }
    barrier();

    ivec3 local = ivec3(gl_LocalInvocationID) + 1;
    int here = local.x + local.y * TILE + local.z * TILE * TILE;
    uint block = tileBlock[here];
    vec3 light = vec3(0.0);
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
                sum += tileLight[here + SIDES[i]];
            }
            vec3 spread = open > 0.0 ? sum / open * LIGHT_SPREAD : vec3(0.0);
            if (isGlassId(id)) {
                spread *= mix(vec3(1.0), glassColor(id), agGlassTint);
            }
            light += spread;
        }
    }
    ivec3 texel = ivec3(gl_GlobalInvocationID);
    if (even) {
        imageStore(light_b_img, texel, vec4(light, 1.0));
    } else {
        imageStore(light_a_img, texel, vec4(light, 1.0));
    }
}
