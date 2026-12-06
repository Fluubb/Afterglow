#ifndef UNIFORMS_GLSL
#define UNIFORMS_GLSL
uniform mat4 gbufferModelView;
uniform mat4 gbufferModelViewInverse;
uniform mat4 gbufferProjection;
uniform mat4 gbufferProjectionInverse;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;
uniform vec3 cameraPosition;
uniform vec3 sunPosition;
uniform vec3 shadowLightPosition;
uniform vec3 upPosition;
uniform float rainStrength;
uniform float thunderStrength;
uniform float wetness;
uniform float frameTimeCounter;
// The game's clock in seconds, smooth from frame to frame (Afterglow's own; it repeats every hundred days).
uniform float afterglowWorldSeconds;
uniform float viewWidth;
uniform float viewHeight;
uniform float near;
uniform float far;
uniform float cloudHeight;
uniform int isEyeInWater;
uniform float blindness;
uniform float darknessFactor;
uniform float nightVision;
uniform ivec2 eyeBrightnessSmooth;
uniform vec3 fogColor;
uniform float frameTime;
uniform int frameCounter;
// The time of day (0 at sunrise, 6000 noon, 24000 a day) and the day.
uniform int worldTime;
uniform int worldDay;
uniform int heldBlockLightValue;
uniform int heldBlockLightValue2;
// Mood: see the uniform.* lines of shaders.properties.
uniform float agFogDensity;
uniform vec3 agFogTint;
uniform float agSunStrength;
uniform vec3 agSunTint;
uniform float agMoonStrength;
uniform float agSkyStrength;
uniform vec3 agSkyTint;
uniform vec3 agSkyWeather;
uniform vec3 agHighCloud;
uniform float agBlockWarmth;
uniform float agExposureBias;
uniform float agVignette;
uniform float agBloomStrength;
uniform float agTonemap;
// Grading (see shaders.properties; the chosen look is already folded in): white balance, tint, contrast, vibrance;
// lift, gamma, gain, saturation; split toning (shadow hue and amount, highlight hue and amount) of the player and of
// the look; tone balance and low-light colour.
uniform vec4 agColorMix;
uniform vec4 agToneMix;
uniform vec4 agSplit;
uniform vec4 agLookSplit;
uniform vec2 agFinish;
// Auto exposure: how far toward the key, adaptation speed, how far it may brighten in stops, metering; how far it
// may darken in stops.
uniform vec4 agExposureMix;
uniform float agExposureDarken;
uniform vec3 agWaterTint;
uniform float agHot;
uniform float agCold;
// The air of the biome the camera is in: x how thick the haze is against the usual, yzw its tint.
uniform vec4 agFogMood;
// The water the camera is in, by biome: x thickness, y light shafts, z how deep they reach, w motes; and its colour.
uniform vec4 agWaterMood;
uniform vec3 agWaterColor;
// The look under water (see shaders.properties, where each underwater style is a row of these): x the style, y shaft
// edge softness, z mote roundness, w mote trail; the shafts' size, reach, speed and glimmer; the water's absorption,
// haze brightness, darkening deep down and mote size; the surface window's clarity, mirror and rim softness; a tint.
uniform vec4 agUnderLook;
uniform vec4 agUnderShafts;
uniform vec4 agUnderMedium;
uniform vec3 agUnderWindow;
uniform vec3 agUnderTint;
// The finer controls (see shaders.properties): block light, darkest light, ambient occlusion, emission; light shafts,
// cloud cover, rain wetness, foliage glow; water reflections, caustics, wave height, wave speed; plant sway.
uniform vec4 agLightMix;
// How strongly stained glass colours light through it (Glass Tint).
uniform float agGlassTint;
uniform vec4 agAirMix;
uniform vec4 agWaterMix;
uniform float agPlantSway;
// Sunrise and sunset: golden hour, twilight bands, afterglow, alpenglow; dawn mist, water glitter, haze clearing, air warmth.
uniform vec4 agTwilight;
uniform vec4 agTwilight2;
uniform vec4 agWeather;
uniform vec4 agWeatherFront;
uniform vec4 agAirMemory;
// The clouds: altitude offset (blocks), speed, wind direction (degrees from east toward south); and their tint.
uniform vec4 agClouds;
// Blocks the Cumulus base sits above (or below) the layer, by the time of day, the biome's air and the rain.
uniform float agCloudBase;
// How far the evening has flattened the near Cumulus (shaders.properties; 0 by day, 1 by night).
uniform float agEvening;
uniform vec3 agCloudTint;
uniform vec4 agCumulus;
// How much Cumulus frays into wisps (Wisps), in x.
uniform vec4 agWisps;
// How far a Cumulus giant is drawn as one storm tower (Giant Form).
uniform float agGiantForm;
// Where Cumulus clusters form: x Near Clouds, y Far Clouds, z Cloud Day Cycle, w Clear Sun.
uniform vec4 agCloudMix;
// x Near Distance (blocks; 0: the render distance), y Giant Size, z Anvils, w Cloud Shadows.
uniform vec4 agCloudMix2;
// How damp the camera's biome is (swamps and jungles 1), eased: damp mornings bring more low cloud.
uniform float agHumid;
uniform float agCloudWrap;
// How much low cloud lies on the high slopes (lib/clouds/mountain.glsl): the camera's biome, eased, by Mountain Clouds.
uniform float agMountain;
// The same for the mountain weather Cumulus takes part in (mountain biomes only).
uniform float agMountainRange;
// The water's surface style, its preset folded in: x how much of the game's water texture shows, y how clear the
// water is, z how wide its waves are, w how high; and x the style (0 pillow, 1 glass, 2 vivid), y foam, z how
// mirror-like it may get at a slant, w how much fine detail the waves carry.
uniform vec4 agWaterStyle;
uniform vec4 agWaterLook;
// x how much the crests show (0 with Crests off or on the glass style), y 1 for pixelated foam, 0 for smooth, z how far
// the shore's foam reaches (Foam Width), w how big the water by the camera is (1 the sea, 0 a lake or river; eased).
uniform vec4 agWaterFoam;
#endif
