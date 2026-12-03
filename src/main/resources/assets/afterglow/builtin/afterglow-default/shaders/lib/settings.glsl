#ifndef SETTINGS_GLSL
#define SETTINGS_GLSL
/*
const int colortex1Format = RGBA8;
const int colortex2Format = RGBA8;
const int colortex5Format = RGBA16F;
const int colortex6Format = RGBA8;
*/

// Quality (performance) options: compile-time switches, set by the presets.
#define SHADOWS
const int shadowMapResolution = 2048; // [512 1024 2048 4096]
const float shadowDistance = 128.0; // [64.0 96.0 128.0 160.0 192.0]
const float sunPathRotation = -25.0; // [-40.0 -30.0 -25.0 -20.0 -10.0 0.0]
#define SHADOW_TAPS 8 // [1 4 8 16]
#define RENDER_SCALE 1.0 // [0.5 0.67 0.75 1.0]
#define TAAU_SHARPNESS 0.25 // [0.0 0.25 0.5 0.75 1.0]
#define REFLECTIONS 3 // [0 1 2 3]
#define SCREEN_REFLECTION_STEPS 40 // [16 40]
#define WORLD_REFLECTION_RANGE 128 // [64 96 128 192]
#define WATER_REFRACTION
#define BLOOM
#define BLOOM_LEVELS 6 // [4 5 6]
#define AUTO_EXPOSURE
// Far Horizon: the ground carried on beyond the loaded world (lib/horizon.glsl).
#define FAR_HORIZON
#define CLOUDS 3 // [0 1 2 3 4]
// How finely the clouds with depth (Blocky, Cumulus) are drawn: 1 low, 2 medium, 3 high, 4 ultra.
#define CLOUD_QUALITY 2 // [1 2 3 4]
// How far out Cumulus clouds are drawn, in blocks.
#define CUMULUS_DISTANCE 12000 // [1000 2000 3000 4000 6000 8000 12000 16000]
// The sun's shape: 1 square (a square core in soft square bands of glow), 2 vanilla+ (the game's own sun texture,
// upright, with very wide square bands and a glint), 0 round.
#define SUN_SHAPE 1 // [1 2 0]
// Turns the sun's square by this many degrees from where its shape puts it (Square: along its path; Vanilla+: upright).
#define SUN_TILT 0 // [-45 -30 -20 -15 -10 -5 0 5 10 15 20 30 45]
#define AO_SAMPLES 8 // [0 4 8 12]
#define VOLUMETRIC_LIGHT 6 // [0 6 12]
#define WAVING_WATER
#define WAVING_PLANTS
// Coloured block light (lib/blocklight.glsl): light that takes its source's colour and flows round blocks, through a
// copy of the blocks around the camera that the mod fills from the level. LIGHT_RANGE is its width in blocks.
#define COLORED_LIGHT 1 // [0 1]
#define LIGHT_RANGE 192 // [64 96 128 192]
// Sharp shadows from block light (lib/blockshadows.glsl): how many of the nearest lights each surface traces.
#define BLOCK_SHADOWS 4 // [0 2 4]
// The far surface is drawn by deferred2, which runs where Afterglow draws the clouds, in the overworld.
#if defined FAR_HORIZON && CLOUDS >= 2 && !defined NETHER && !defined END
#define HORIZON
#endif
// The Nether and the End have no sun to cast shadows (their programs are switched off in shaders.properties).
#if defined NETHER || defined END
#undef SHADOWS
#endif
// World reflections need the pack's images and the shadow pass, which builds their copy of the world; without them
// World and Screen + World show what Screen does.
#if REFLECTIONS >= 2 && defined SHADOWS && defined IRIS_FEATURE_CUSTOM_IMAGES && !defined NETHER && !defined END
#define WORLD_REFLECTIONS
#endif
// Coloured light needs only the pack's images: it runs in every dimension, with or without shadows.
#if COLORED_LIGHT == 1 && defined IRIS_FEATURE_CUSTOM_IMAGES
#define COLORED_LIGHTING
#endif
#if BLOCK_SHADOWS > 0 && defined COLORED_LIGHTING
#define BLOCK_SHADOWS_ON
#endif
#if defined BLOOM || defined AUTO_EXPOSURE
/*
const int colortex0Format = RGBA16F;
*/
#else
/*
const int colortex0Format = R11F_G11F_B10F;
*/
#endif

// Look (mood) options: never read here as macros. They reach the shaders as the ag* uniforms of shaders.properties,
// which follow them live. They are defined only so the pack's option list holds them.
#define FOG_DENSITY 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0 2.5 3.0 4.0 6.0 8.0 12.0 16.0]
#define FOG_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define FOG_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define FOG_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SUN_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define SUN_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SUN_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SUN_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define MOON_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define SKY_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define SKY_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SKY_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SKY_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define BLOCK_LIGHT_WARMTH 0.5 // [0.0 0.25 0.5 0.75 1.0]
#define EXPOSURE_BIAS 0.0 // [-2.0 -1.5 -1.0 -0.75 -0.5 -0.25 0.0 0.25 0.5 0.75 1.0 1.5 2.0]
#define SATURATION 1.0 // [0.0 0.25 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.75 2.0]
#define GRADE_LIFT 0.0 // [-0.1 -0.075 -0.05 -0.025 0.0 0.025 0.05 0.075 0.1]
#define GRADE_GAMMA 1.0 // [0.6 0.7 0.8 0.85 0.9 0.95 1.0 1.05 1.1 1.15 1.2 1.3 1.4]
#define GRADE_GAIN 1.0 // [0.6 0.7 0.8 0.85 0.9 0.95 1.0 1.05 1.1 1.15 1.2 1.3 1.4]
#define VIGNETTE 0.25 // [0.0 0.25 0.5 0.75 1.0]
#define BLOOM_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0 3.0]
#define TONEMAP 4 // [4 0 1 2 3]
// Colour grading.
#define LOOK 0 // [0 1 2 3 4 5 6]
#define LOOK_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5]
#define WHITE_BALANCE 0.0 // [-1.0 -0.9 -0.8 -0.7 -0.6 -0.5 -0.4 -0.3 -0.2 -0.1 0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0]
#define TINT 0.0 // [-1.0 -0.9 -0.8 -0.7 -0.6 -0.5 -0.4 -0.3 -0.2 -0.1 0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0]
#define CONTRAST 0.0 // [-0.3 -0.25 -0.2 -0.15 -0.1 -0.05 0.0 0.05 0.1 0.15 0.2 0.25 0.3]
#define VIBRANCE 0.0 // [-0.5 -0.25 0.0 0.25 0.5 0.75 1.0]
#define SHADOW_HUE 210 // [0 30 60 90 120 150 180 210 240 270 300 330]
#define SHADOW_TINT 0.0 // [0.0 0.05 0.1 0.15 0.2 0.3 0.4 0.5 0.75 1.0]
#define HIGHLIGHT_HUE 30 // [0 30 60 90 120 150 180 210 240 270 300 330]
#define HIGHLIGHT_TINT 0.0 // [0.0 0.05 0.1 0.15 0.2 0.3 0.4 0.5 0.75 1.0]
#define TONE_BALANCE 0.0 // [-0.3 -0.2 -0.1 0.0 0.1 0.2 0.3]
#define LOW_LIGHT 0.5 // [0.0 0.25 0.5 0.75 1.0]
// Auto exposure.
#define METERING 1 // [0 1 2]
#define ADAPT_STRENGTH 0.7 // [0.0 0.25 0.5 0.6 0.7 0.8 0.9 1.0]
#define ADAPT_SPEED 1.0 // [0.25 0.5 1.0 2.0 4.0]
#define EXPOSURE_BRIGHTEN 0.25 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0 3.0]
#define EXPOSURE_DARKEN 1.5 // [0.0 0.5 1.0 1.5 2.0 3.0]
#define WATER_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define WATER_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define WATER_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
// Lighting.
#define BLOCK_LIGHT_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define MIN_LIGHT 1.0 // [0.0 0.5 1.0 2.0 4.0 8.0]
#define AO_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5]
#define EMISSION_STRENGTH 1.0 // [0.0 0.5 0.75 1.0 1.5 2.0 3.0]
#define GLASS_TINT 1.0 // [0.0 0.25 0.5 0.75 1.0]
#define FOLIAGE_GLOW 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
// Atmosphere.
#define BIOME_MOOD 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0]
#define LIGHT_SHAFT_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0 3.0]
#define CLOUD_COVERAGE 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define CLOUD_ALTITUDE 0 // [-64 -32 0 32 64 96 128 192 256]
// How far the Cumulus base climbs as the day warms (a live option, read through agCloudBase; 0 = one height all day).
#define CLOUD_BASE_RISE 1.0 // [0.0 0.5 1.0 1.5 2.0]
// How dark the shade the Cumulus casts on the ground in the sun (a live option, read through agCloudMix2.w; 0 = none).
#define CLOUD_SHADOWS 1.0 // [0.0 0.5 1.0]
// Whether the tallest giants stop at a tropopause (a live option, read through agCloudMix2.z; 0 = no cap).
#define ANVILS 1.0 // [0.0 0.5 1.0 1.5 2.0]
#define CLOUD_SPEED 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0 3.0]
#define WIND_DIRECTION 20 // [0 20 45 90 135 180 225 270 315]
#define CLOUD_THICKNESS 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]
// Cumulus: the width of every shape, how much of the world grows towers, how tall they rise, how fast the shapes
// boil, and how wide a gap the clouds leave round terrain that reaches into them (0 none).
#define CUMULUS_SIZE 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]
#define TOWER_AMOUNT 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0]
#define TOWER_HEIGHT 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]
#define CLOUD_TURBULENCE 1.0 // [0.0 0.25 0.5 1.0 1.5 2.0]
#define CLOUD_WRAP 1.0 // [0.0 0.5 1.0 1.5 2.0]
// Cumulus clusters (lib/clouds/clusters.glsl): how many clouds form round the player and how many massive ones far
// off, how much the time of day changes that mix, and how strongly clouds keep clear of the low sun.
#define NEAR_CLOUDS 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0]
#define FAR_CLOUDS 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0]
#define CLOUD_DAY_CYCLE 1.0 // [0.0 0.25 0.5 0.75 1.0]
#define CLEAR_SUN 1.0 // [0.0 0.25 0.5 0.75 1.0]
// How far round the player counts as near, in blocks (0: the render distance, at least 512), and how big the clouds
// that form beyond it grow.
#define NEAR_DISTANCE 1000 // [0 512 1000 1500 2000 3000 4000 6000]
#define GIANT_SIZE 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0]
#define MOUNTAIN_CLOUDS 1.0 // [0.0 0.5 1.0 1.5 2.0]
// How much Cumulus frays into wisps (a live option, read as agWisps.x; 0 = none).
#define WISPS 1.0 // [0.0 0.5 1.0 1.5 2.0]
// How far Cumulus heads billow into bumps on bumps (a live option, read as agWisps.y; 0 = smooth outlines), and how
// much the shapes' size differs from one stretch of sky to the next (agWisps.z; 0 = one size everywhere).
#define CLOUD_PUFFINESS 1.0 // [0.0 0.5 1.0 1.5 2.0]
#define SIZE_VARIETY 1.0 // [0.0 0.5 1.0 1.5 2.0]
// How far a giant's cluttered edges (speckle where its small shapes alone decide the outline) are calmed and merged
// into wisps (a live option, read as agWisps.w; 0 = left as they are).
#define GIANT_MERGE 1.0 // [0.0 0.5 1.0 1.5 2.0]
// How far a giant is drawn as one storm tower rather than a cone of foam (a live option, read as agGiantForm; 0 = the
// giants as before).
#define GIANT_FORM 1.0 // [0.0 0.25 0.5 0.75 1.0]
// Cumulus shapes come from a 3D noise volume shadowcomp1 bakes, where the pack's images and the shadow pass (which
// runs the bake) are there and Afterglow runs its cloudmarch pass (AFTERGLOW_PASS_CLOUDMARCH), which marches them at
// low resolution; elsewhere from the 2D noise, at a lower quality, marched per pixel.
#if defined IRIS_FEATURE_CUSTOM_IMAGES && defined SHADOWS && CLOUDS == 4 && defined AFTERGLOW_PASS_CLOUDMARCH
#define CUMULUS_NOISE_3D
#endif
// How finely Cumulus is marched where it has its noise volume (Cloud Resolution): 1 one pixel in every 4 x 4 block of
// the screen each frame, 2 one in every 2 x 2, 3 every pixel. The march (Afterglow's cloudmarch pass) is built up over
// frames into a history (lib/clouds/temporal.glsl), so even Full keeps one, moved a quarter pixel each frame.
// Elsewhere (no images, no shadows or no pass) Cumulus is marched for every pixel with no history, as Blocky is.
#define CLOUD_RESOLUTION 2 // [1 2 3]
#ifdef CUMULUS_NOISE_3D
#define CLOUD_LOWRES
#endif
// The share of the screen the low-resolution images hold each way, and the block of pixels one of their texels covers.
#if CLOUD_RESOLUTION == 1
#define CLOUD_SCALE 0.25
#define CLOUD_STEP 4
#elif CLOUD_RESOLUTION == 3
#define CLOUD_SCALE 1.0
#define CLOUD_STEP 1
#else
#define CLOUD_SCALE 0.5
#define CLOUD_STEP 2
#endif
// They part round the ground near the player (lib/clouds/ground.glsl), which shadowcomp2 finds from the shadow map,
// in the overworld's programs that march them (GLSL 430; water reads the clouds without a march).
#if defined CUMULUS_NOISE_3D && !defined NETHER && !defined END && !defined CLOUDS_NO_MARCH
#define CLOUD_GROUND
#endif
// Cumulus comes in clusters with lives of their own (lib/clouds/clusters.glsl) where the pack's images and the
// shadow pass (after which shadowcomp3 keeps them) exist; elsewhere it is one field over the whole sky.
#if defined IRIS_FEATURE_CUSTOM_IMAGES && defined SHADOWS && CLOUDS == 4 && !defined NETHER && !defined END
#define CLOUD_CLUSTERS
#endif
#define CLOUD_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define CLOUD_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define CLOUD_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define RAIN_WETNESS 1.0 // [0.0 0.25 0.5 0.75 1.0]
// Sunrise and sunset.
#define GOLDEN_HOUR 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5]
#define AIR_WARMTH 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]
#define TWILIGHT_BANDS 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0]
#define AFTERGLOW 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0]
#define ALPENGLOW 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0]
#define DAWN_MIST 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0]
#define HAZE_CLEARING 0.5 // [0.0 0.25 0.5 0.75]
#define WATER_GLITTER 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0]
// Weather: each day a type of its own (live options, read only through custom uniforms).
#define WEATHER_VARIETY 1 // [0 1 2]
#define WEATHER_LOCK 0 // [0 1 2 3 4 5 6 7 8]
#define CLOUD_VARIETY 1 // [0 1 2]
#define FOG_VARIETY 1 // [0 1 2]
#define WEATHER_SPEED 1.0 // [0.5 1.0 2.0]
#define WEATHER_SEED 0 // [0 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15]
#define WEATHER_LAYERS 1 // [0 1]
// Water.
#define REFLECTION_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5]
#define CAUSTICS_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define WAVE_HEIGHT 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define WAVE_SPEED 1.0 // [0.25 0.5 0.75 1.0 1.25 1.5 2.0]
// Surface style: 1 glass (clear, the game's texture as streaks, wide shallow waves), 2 vivid (no texture, coloured by
// depth, finer waves), 0 pillow (soft rounded waves through a deep colour).
#define WATER_STYLE 1 // [1 2 0]
#define WATER_TEXTURE 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0]
#define WATER_CLARITY 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0 3.0]
#define WAVE_WIDTH 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0 3.0]
#define WATER_FOAM 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0]
// How far the shore's foam reaches out over the water on a sea beach, about a block at 1; less on lakes and rivers.
#define FOAM_WIDTH 0.7 // [0.25 0.4 0.55 0.7 0.85 1.0 1.25 1.5]
// Foam drawn in crisp squares, sixteen to a block like the game's textures (1), or soft (0).
#define FOAM_STYLE 1 // [1 0]
// Pointed swells with white caps on the vivid and pillow styles.
#define WATER_CRESTS 1 // [1 0]
#define UNDERWATER_SHAFTS 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define UNDERWATER_MOTES 1.0 // [0.0 0.5 1.0 1.5 2.0 3.0]
#define UNDERWATER_VISIBILITY 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]
#define BIOME_WATER 1 // [0 1]
// The look under water: 3 follows the surface style, or 1 glass, 2 vivid, 0 pillow on its own (shaders.properties
// turns it into the agUnder* uniforms).
#define UNDERWATER_STYLE 3 // [3 1 2 0]
// The light shafts under water: how wide, how soft their edges against the style's, how deep they reach, how quickly
// they come and go, and how much the waves make them glimmer.
#define SHAFT_SIZE 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]
#define SHAFT_SOFTNESS 0.0 // [-1.0 -0.5 -0.25 0.0 0.25 0.5 1.0]
#define SHAFT_REACH 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]
#define SHAFT_SPEED 1.0 // [0.25 0.5 0.75 1.0 1.5 2.0]
#define UNDERWATER_GLIMMER 1.0 // [0.0 0.5 1.0 1.5 2.0]
// The motes: how big, square or round (0 the style's, 1 square, 2 round), and how long their trails.
#define MOTE_SIZE 1.0 // [0.5 0.75 1.0 1.5 2.0]
#define MOTE_SHAPE 0 // [0 1 2]
#define MOTE_TRAILS 1.0 // [0.0 0.5 1.0 1.5 2.0]
// The water itself: how quickly it takes red and then green out of the light, how bright its haze is, and how much
// darker it gets deep down.
#define UNDERWATER_ABSORPTION 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]
#define UNDERWATER_HAZE 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]
#define UNDERWATER_DEPTH_DARKENING 1.0 // [0.0 0.5 1.0 1.5 2.0]
// The surface seen from below: how clearly the world above shows in its window, how bright its mirror is, and how
// soft the window's rim is against the style's.
#define WINDOW_CLARITY 1.0 // [0.5 0.75 1.0 1.25 1.5]
#define MIRROR_STRENGTH 1.0 // [0.0 0.5 1.0 1.5]
#define WINDOW_SOFTNESS 0.0 // [-1.0 -0.5 0.0 0.25 0.5 1.0]
#define UNDERWATER_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define UNDERWATER_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define UNDERWATER_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
// World.
#define PLANT_SWAY 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]

#define MAT_PLANT 1
#define MAT_WATER 2
#define MAT_LIGHT 3
#define MAT_LEAVES 4
// The upper half of a two-block plant.
#define MAT_PLANT_UPPER 5
#define MAT_METAL 6
#define MAT_GLASS 7
// Blocks that give a little light and glow only faintly: amethyst, glow lichen.
#define MAT_LIGHT_FAINT 8
#endif
