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

const ivec3 SIDES[6] = ivec3[6](ivec3(1, 0, 0), ivec3(-1, 0, 0), ivec3(0, 1, 0), ivec3(0, -1, 0), ivec3(0, 0, 1),
    ivec3(0, 0, -1));

void main() {
    ivec3 texel = ivec3(gl_GlobalInvocationID);
    bool even = frameCounter % 2 == 0;
    ivec3 start = windowStart(cameraPositionInt);
    ivec3 before = windowStart(previousCameraPositionInt);
    ivec3 cell = cellOf(texel, start);
    vec3 light = vec3(0.0);
    if (cellKnown(cell)) {
        uint block = blockAt(cell);
        int id = int(block & 0xFFu);
        float emission = float((block >> 8) & 0xFu) / 15.0;
        if (emission > 0.0) {
            light = lightColor(id) * emission * LIGHT_SOURCE;
        }
        if (!stopsLight(block)) {
            vec3 sum = vec3(0.0);
            float open = 0.0;
            for (int i = 0; i < 6; i++) {
                ivec3 next = cell + SIDES[i];
                if (!inWindow(next, start) || !cellKnown(next)) {
                    // Past the window's edge light leaves for good.
                    open += inWindow(next, start) ? 0.0 : 1.0;
                    continue;
                }
                uint nextBlock = blockAt(next);
                if (stopsLight(nextBlock) && ((nextBlock >> 8) & 0xFu) == 0u) {
                    // A wall sends none back. One that glows (glowstone, a sea lantern) holds just its own light and
                    // gives it to the cells beside it like any other source.
                    continue;
                }
                open += 1.0;
                // Last frame's light for that cell, if last frame's window held it.
                ivec3 at = texelOf(next);
                if (cellOf(at, before) == next) {
                    sum += (even ? imageLoad(light_a_img, at) : imageLoad(light_b_img, at)).rgb;
                }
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
