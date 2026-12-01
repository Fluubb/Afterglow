// Stand-ins for the game's uniforms on a clear day in plains; the sky (lib/sky.glsl) and the haze (lib/fog.glsl) are
// the pack's own.
#define texture2D texture
#define SUN_SHAPE 1
#define SUN_TILT 0
uniform vec3 cameraPosition;
uniform vec3 sunDirW;
uniform int frameCounter;
uniform float viewHeight;
uniform float uSigma;
uniform float uCoverage;
const mat4 gbufferModelViewInverse = mat4(1.0);
uniform float uFov;
#define gbufferProjection mat4(1.0 / tan(radians(uFov) * 0.5))
const float far = 256.0;
#define shadowLightPosition sunDirW
#define sunPosition sunDirW
const vec3 upPosition = vec3(0.0, 1.0, 0.0);
const float cloudHeight = 192.0;
const vec4 agClouds = vec4(0.0, 1.0, 0.0, 1.0);
// No weather front under way (lib/weather.glsl): coverage reads as the uCoverage slider sets it.
const vec4 agWeatherFront = vec4(1.0, 1.0, 0.0, 6000.0);
const float afterglowWorldSeconds = 100.0;
const float rainStrength = 0.0;
const float thunderStrength = 0.0;
const float wetness = 0.0;
const int isEyeInWater = 0;
const float frameTimeCounter = 100.0;
// Outdoors in daylight, in a biome with no mood of its own (plains).
const ivec2 eyeBrightnessSmooth = ivec2(0, 240);
const float agHot = 0.0;
const float agCold = 0.0;
const vec3 agFogTint = vec3(1.0);
const vec4 agFogMood = vec4(1.0);
// A locked weather type (render.js sets agFogDensity and uCoverage from its scales); the haze scale itself is only
// divided back out in the Nether and the End.
const vec4 agWeather = vec4(1.0, 1.0, 1.0, 1.0);
#define agAirMix vec4(1.0, uCoverage, 1.0, 1.0)
const vec3 agSunTint = vec3(1.0);
uniform float agSunStrength;
const float agMoonStrength = 1.0;
const float agSkyStrength = 1.0;
const vec4 agTwilight = vec4(1.0);
uniform float agFogDensity;
uniform vec3 agCloudTint;
uniform vec3 agSkyTint;
uniform vec3 agSkyWeather;
uniform vec3 agHighCloud;
const vec4 agTwilight2 = vec4(1.0);
// The pack's own lib/sky.glsl goes here (build.js): the sky's colour, the sun's light and the golden hour are real.
//SKY
