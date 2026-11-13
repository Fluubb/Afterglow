#version 430 compatibility
// Shades block light in its colour (lib/blocklight.glsl), which needs GLSL 430.
#define BLOCK_LIGHT_READER
// Only here are block-light shadows traced (lib/blockshadows.glsl).
#define BLOCK_SHADOW_TRACER
// deferred2 draws the clouds and fills colortex5 afterwards when CLOUDS >= 2 in the overworld.
#include "/lib/settings.glsl"
#if CLOUDS >= 2
#define CLOUDS_IN_DEFERRED2
#endif
#if defined SHADOWS && SHADOW_TAPS > 1
#define DEFERRED_HAS_SHADOW
#endif
#include "/program/deferred1.glsl"
