#version 430 compatibility
// Shades block light in its colour (lib/blocklight.glsl), which needs GLSL 430.
#define BLOCK_LIGHT_READER
// Only here are block-light shadows traced (lib/blockshadows.glsl).
#define BLOCK_SHADOW_TRACER
#define NETHER
#include "/program/deferred1.glsl"
