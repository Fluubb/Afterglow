// Stand-ins for lib/fog.glsl, lib/sky.glsl and the uniforms, for a fixed clear day.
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
float sunHeight() { return dot(normalize(sunPosition), upPosition); }
float goldenHour() { float h = sunHeight(); return min(smoothstep(-0.12, 0.0, h) * (1.0 - smoothstep(0.05, 0.55, h)), 1.0); }
vec3 sunTransmittance(float h) {
    float airMass = 1.0 / (max(h, 0.0) * 0.97 + 0.03);
    vec3 through = exp(-vec3(0.028, 0.1, 0.22) * (airMass - 1.0));
    float warmth = goldenHour() * smoothstep(0.03, 0.15, h) * 0.7;
    return through * mix(vec3(1.0), vec3(1.05, 0.84, 0.6), warmth);
}
float scatterPhase(float c, float g) { return (1.0 - g * g) / (12.566 * pow(1.0 + g * g - 2.0 * g * c, 1.5)); }
vec3 skyColor(vec3 d) {
    float up = clamp(d.y, 0.0, 1.0);
    return mix(vec3(0.55, 0.68, 0.85), vec3(0.16, 0.33, 0.72), pow(up, 0.45));
}
vec3 skyAmbient() { return skyColor(vec3(0.0, 1.0, 0.0)); }
float hazeAmount(vec3 viewPos) {
    float d = length(viewPos);
    return 1.0 - exp(-d * 0.25 * 0.0008 * 0.6);
}
vec3 hazeColorTo(vec3 d) { return skyColor(vec3(d.x, 0.02, d.z)); }
