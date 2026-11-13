#ifndef BLOCKLIGHT_GLSL
#define BLOCKLIGHT_GLSL
// Coloured block light. The mod keeps a copy of the blocks around the camera (afterglow.blockVolume in
// shaders.properties), filled from the level itself, so caves and the Nether are in it as well as what the sun sees:
//   blocks_img    one cell per block: bits 0-7 the block's material id (lib/materials.glsl), 8-11 the light it gives
//                 (0-15), bit 12 set where it stops light, bit 13 where it stands solid though light passes it
//                 (slabs, stairs, glass, ice, fences, leaves);
//   sections_img  one texel per 16x16x16 section: the stamp of the section held there now (blockStamp), 0 if none.
// Both are a window of whole sections around the camera's section, kept toroidally: a world cell lives at its
// coordinates modulo the size, so as the camera moves only the sections coming in are written, over those that left.
// The window starts LIGHT_SIZE / 32 sections before the section boundary nearest the camera, as the mod's BlockVolume.
// begin spreads light through it, one step a frame, into light_a_img on odd frames and light_b_img on even ones;
// lightAt reads the one written this frame. Needs GLSL 430; defined only with COLORED_LIGHTING (lib/settings.glsl).
#ifdef COLORED_LIGHTING
#include "/lib/materials.glsl"

#if LIGHT_RANGE == 64
const ivec3 LIGHT_SIZE = ivec3(64, 64, 64);
#elif LIGHT_RANGE == 96
const ivec3 LIGHT_SIZE = ivec3(96, 64, 96);
#elif LIGHT_RANGE == 192
const ivec3 LIGHT_SIZE = ivec3(192, 96, 192);
#else
const ivec3 LIGHT_SIZE = ivec3(128, 96, 128);
#endif
// The light a level-15 source puts into its own cell; begin's spreading carries it outward from there.
const float LIGHT_SOURCE = 1.0;
// What one step of spreading keeps: with the average of the open neighbours, light reaches about 15 blocks.
const float LIGHT_SPREAD = 0.94;

uniform usampler3D blocks_sampler;
uniform usampler3D sections_sampler;
uniform ivec3 cameraPositionInt;
uniform ivec3 previousCameraPositionInt;

// Modulo that stays positive for negative coordinates (GLSL's % is undefined for them).
ivec3 positiveMod(ivec3 a, ivec3 b) {
    return a - b * ivec3(floor(vec3(a) / vec3(b)));
}

// The first world cell of the window, for a camera standing in the given block: half the window before the section
// boundary nearest it, as the mod's BlockVolume.windowStart.
ivec3 windowStart(ivec3 cameraBlock) {
    ivec3 sections = LIGHT_SIZE / 16;
    return (((cameraBlock + 8) >> 4) - sections / 2) * 16;
}

bool inWindow(ivec3 cell, ivec3 start) {
    return all(greaterThanEqual(cell, start)) && all(lessThan(cell, start + LIGHT_SIZE));
}

ivec3 texelOf(ivec3 cell) {
    return positiveMod(cell, LIGHT_SIZE);
}

// The world cell a texel holds while the window starts at start.
ivec3 cellOf(ivec3 texel, ivec3 start) {
    return start + positiveMod(texel - start, LIGHT_SIZE);
}

uint blockStamp(ivec3 section) {
    return 0x80000000u | uint(section.x & 0x7FF) | (uint(section.z & 0x7FF) << 11) | (uint(section.y & 0x1FF) << 22);
}

// True when the mod has written the section this cell is in: until then its texels may hold another section.
bool cellKnown(ivec3 cell) {
    ivec3 section = cell >> 4;
    return texelFetch(sections_sampler, positiveMod(section, LIGHT_SIZE / 16), 0).r == blockStamp(section);
}

uint blockAt(ivec3 cell) {
    return texelFetch(blocks_sampler, texelOf(cell), 0).r;
}

bool stopsLight(uint block) {
    return (block & 0x1000u) != 0u;
}

// A block water breaks against: any solid one, whether or not light passes it (not water, plants or air).
bool standsSolid(uint block) {
    return (block & 0x3000u) != 0u;
}

uniform sampler3D light_a_sampler;
uniform sampler3D light_b_sampler;

#ifdef LIGHT_WRITER
layout(r11f_g11f_b10f) uniform image3D light_a_img;
layout(r11f_g11f_b10f) uniform image3D light_b_img;
#else

vec3 lightTexel(ivec3 texel) {
    return (frameCounter % 2 == 0 ? texelFetch(light_b_sampler, texel, 0) : texelFetch(light_a_sampler, texel, 0)).rgb;
}

// The spread light at a surface, linear: read half a block in front of it along its normal (worldNormal, unit, in
// world axes), blended between the eight nearest cells by the sampler, so no block edges show. Walls and cells not
// known yet hold no light, so they only make the answer dimmer, never another colour, and the shading uses only its
// colour. weight is how far the answer holds: 1 well inside the window, falling to 0 over its last 8 cells.
vec3 lightAt(vec3 playerPos, vec3 worldNormal, out float weight) {
    vec3 cameraFract = cameraPosition - vec3(cameraPositionInt);
    // In cell-centre units: cell c's centre is at c + 0.5.
    vec3 p = playerPos + cameraFract + worldNormal * 0.5 - 0.5;
    ivec3 base = ivec3(floor(p)) + cameraPositionInt;
    ivec3 start = windowStart(cameraPositionInt);
    vec3 centre = p + vec3(cameraPositionInt) + 0.5;
    vec3 fromEdge = min(centre - vec3(start), vec3(start + LIGHT_SIZE) - centre);
    weight = smoothstep(0.0, 8.0, min(fromEdge.x, min(fromEdge.y, fromEdge.z)));
    if (weight <= 0.0) {
        return vec3(0.0);
    }
    ivec3 texel = texelOf(base);
    if (any(equal(texel, LIGHT_SIZE - 1))) {
        // The image wraps here but its sampler doesn't: the nearest cell alone.
        return lightTexel(texelOf(ivec3(floor(p + 0.5)) + cameraPositionInt));
    }
    vec3 uv = (vec3(texel) + fract(p) + 0.5) / vec3(LIGHT_SIZE);
    return (frameCounter % 2 == 0 ? texture(light_b_sampler, uv) : texture(light_a_sampler, uv)).rgb;
}

uniform int afterglowHeldBlockId;
uniform int afterglowHeldBlockId2;

float lightLuma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

// The torch's colour in lightColor: Torch Warmth turns it into the warm light the pack had before coloured light, and
// every other colour the same way, so the option still means "more or less firelight".
const vec3 TORCH_LIGHT = vec3(1.0, 0.62, 0.3);

// A light's colour as the shading uses it: shifted by Torch Warmth as the torch's is, as bright as warm.
vec3 shadingColor(vec3 color, vec3 warm) {
    vec3 shifted = color * warm / TORCH_LIGHT;
    return shifted * lightLuma(warm) / max(lightLuma(shifted), 1e-5);
}

// The colour block light has at a surface (viewPos, normal in view space), as bright as warm, today's colour: how
// bright it is stays the game's own light level, placed for the light placed around, held for what the player holds.
// The spread light gives the mix of colours of the sources that reach the point; near the window's edge, where no
// spread light arrives, and where nothing is known yet, it is warm as before.
vec3 blockLightTint(vec3 viewPos, vec3 normal, vec3 warm, float placed, float held) {
    vec3 playerPos = mat3(gbufferModelViewInverse) * viewPos + gbufferModelViewInverse[3].xyz;
    vec3 worldNormal = normalize(mat3(gbufferModelViewInverse) * normal);
    float weight;
    vec3 spread = lightAt(playerPos, worldNormal, weight);
    float luma = lightLuma(spread);
    weight *= smoothstep(0.0, 1e-4, luma);
    vec3 tint = mix(warm, shadingColor(spread / max(luma, 1e-6), warm), weight);
    if (held > placed) {
        int id = isLightId(afterglowHeldBlockId) ? afterglowHeldBlockId : afterglowHeldBlockId2;
        vec3 heldTint = isLightId(id) ? shadingColor(lightColor(id), warm) : warm;
        tint = mix(tint, heldTint, clamp((held - placed) * 4.0 + 0.5, 0.0, 1.0));
    }
    return tint;
}
#endif
#endif
#endif
