// Stand-ins for lib/fog.glsl and the uniforms on a clear day; the sky is the pack's own lib/sky.glsl.
#define texture2D texture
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
#define agAirMix vec4(1.0, uCoverage, 1.0, 1.0)
const vec3 agSunTint = vec3(1.0);
const float agSunStrength = 1.0;
const float agMoonStrength = 1.0;
const float agSkyStrength = 1.0;
const vec4 agTwilight = vec4(1.0);
const float agFogDensity = 0.25;
const vec3 agCloudTint = vec3(1.0);
const vec3 agSkyTint = vec3(1.0);
const vec4 agTwilight2 = vec4(1.0);
// The pack's own lib/sky.glsl goes here (build.js): the sky's colour, the sun's light and the golden hour are real.
//SKY
float hazeAmount(vec3 viewPos) {
    float d = length(viewPos);
    return 1.0 - exp(-d * 0.25 * 0.0008 * 0.6);
}
vec3 hazeColorTo(vec3 d) { return skyColor(normalize(vec3(d.x, 0.02, d.z))); }
