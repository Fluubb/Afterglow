#version 430 compatibility
// Shades block light in its colour (lib/blocklight.glsl), which needs GLSL 430.
#define BLOCK_LIGHT_READER
#include "/program/gbuffers_water.glsl"
