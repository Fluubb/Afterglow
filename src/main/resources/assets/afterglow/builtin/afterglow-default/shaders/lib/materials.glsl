#ifndef MATERIALS_GLSL
#define MATERIALS_GLSL
// The material ids of block.properties (mc_Entity.x - 10000) beyond the single ones in lib/settings.glsl: each light
// colour and each stained glass colour has an id of its own, so coloured light (lib/blocklight.glsl) knows them apart.
//   20-39  lights, by the colour of their light (LIGHT_TORCH ...); MAT_LIGHT 3 is a light of no particular colour
//   40-49  faint lights (only their brightest texels glow, a little); MAT_LIGHT_FAINT 8 likewise
//   50-66  stained glass by dye, then tinted glass; ice stays MAT_GLASS 7
// Every id stays below 255: the world copy of world reflections stores material + 1 in a byte.
#define LIGHT_TORCH 20
#define LIGHT_SOUL 21
#define LIGHT_REDSTONE 22
#define LIGHT_COPPER 23
#define LIGHT_GLOWSTONE 24
#define LIGHT_LAVA 25
#define LIGHT_LAMP 26
#define LIGHT_SEA 27
#define LIGHT_END_ROD 28
#define LIGHT_CRYING 29
#define LIGHT_OCHRE 30
#define LIGHT_VERDANT 31
#define LIGHT_PEARLESCENT 32
#define LIGHT_BERRIES 33
#define FAINT_AMETHYST 40
#define FAINT_LICHEN 41
#define FAINT_SCULK 42
#define GLASS_FIRST 50
#define GLASS_TINTED 66

bool isLightId(int m) {
    return m == MAT_LIGHT || (m >= 20 && m <= 39);
}

bool isFaintLightId(int m) {
    return m == MAT_LIGHT_FAINT || (m >= 40 && m <= 49);
}

bool isGlassId(int m) {
    return m == MAT_GLASS || (m >= GLASS_FIRST && m <= GLASS_TINTED);
}

// The colour of a light's light, linear, about as bright as each other: the game's level gives the strength.
vec3 lightColor(int m) {
    if (m == LIGHT_SOUL) return vec3(0.25, 0.75, 1.0);
    if (m == LIGHT_REDSTONE) return vec3(1.0, 0.12, 0.05);
    if (m == LIGHT_COPPER) return vec3(0.45, 1.0, 0.55);
    if (m == LIGHT_GLOWSTONE) return vec3(1.0, 0.78, 0.45);
    if (m == LIGHT_LAVA) return vec3(1.0, 0.42, 0.12);
    if (m == LIGHT_LAMP) return vec3(1.0, 0.8, 0.55);
    if (m == LIGHT_SEA) return vec3(0.7, 0.92, 1.0);
    if (m == LIGHT_END_ROD) return vec3(0.95, 0.92, 1.0);
    if (m == LIGHT_CRYING) return vec3(0.6, 0.2, 1.0);
    if (m == LIGHT_OCHRE) return vec3(1.0, 0.75, 0.35);
    if (m == LIGHT_VERDANT) return vec3(0.55, 1.0, 0.5);
    if (m == LIGHT_PEARLESCENT) return vec3(1.0, 0.6, 0.95);
    if (m == LIGHT_BERRIES) return vec3(1.0, 0.65, 0.25);
    if (m == FAINT_AMETHYST) return vec3(0.7, 0.35, 1.0);
    if (m == FAINT_LICHEN) return vec3(0.6, 0.95, 0.75);
    if (m == FAINT_SCULK) return vec3(0.2, 0.8, 0.95);
    // Torches, lanterns, fire, campfires, candles, and lights the pack does not name.
    return vec3(1.0, 0.62, 0.3);
}

// What a stained glass block lets through of each colour, linear.
vec3 glassColor(int m) {
    if (m == GLASS_FIRST) return vec3(1.0);                    // white
    if (m == GLASS_FIRST + 1) return vec3(1.0, 0.45, 0.08);    // orange
    if (m == GLASS_FIRST + 2) return vec3(0.85, 0.2, 0.85);    // magenta
    if (m == GLASS_FIRST + 3) return vec3(0.35, 0.65, 1.0);    // light blue
    if (m == GLASS_FIRST + 4) return vec3(1.0, 0.9, 0.15);     // yellow
    if (m == GLASS_FIRST + 5) return vec3(0.45, 1.0, 0.1);     // lime
    if (m == GLASS_FIRST + 6) return vec3(1.0, 0.45, 0.6);     // pink
    if (m == GLASS_FIRST + 7) return vec3(0.3);                // gray
    if (m == GLASS_FIRST + 8) return vec3(0.65);               // light gray
    if (m == GLASS_FIRST + 9) return vec3(0.1, 0.65, 0.7);     // cyan
    if (m == GLASS_FIRST + 10) return vec3(0.5, 0.15, 0.85);   // purple
    if (m == GLASS_FIRST + 11) return vec3(0.12, 0.2, 1.0);    // blue
    if (m == GLASS_FIRST + 12) return vec3(0.5, 0.3, 0.12);    // brown
    if (m == GLASS_FIRST + 13) return vec3(0.3, 0.55, 0.08);   // green
    if (m == GLASS_FIRST + 14) return vec3(1.0, 0.1, 0.08);    // red
    if (m == GLASS_FIRST + 15) return vec3(0.08);              // black
    if (m == GLASS_TINTED) return vec3(0.05);
    return vec3(1.0);
}
#endif
