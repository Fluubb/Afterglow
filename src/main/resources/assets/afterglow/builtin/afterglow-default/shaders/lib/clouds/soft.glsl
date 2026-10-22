#ifndef CLOUDS_SOFT_GLSL
#define CLOUDS_SOFT_GLSL
#include "/lib/clouds/common.glsl"
// Soft clouds: one thin layer of wispy cloud, read once where the eye's ray meets it and lit by how much cloud lies
// between that point and the sun.

// One tile of the noise covers this many blocks: its large shapes come out some 285 blocks across.
const float SOFT_TILE = 9142.0;

// How much cloud there is at a point of the layer: 0 in clear sky, 1 in the thick of a cloud. footprint is how many
// blocks one pixel covers there: the noise has no smaller copies of itself for far away, so its fine detail fades
// out once a pixel spans it, rather than shimmering.
float softCover(vec2 worldXZ, float footprint) {
    vec2 uv = (worldXZ + cloudWind()) / SOFT_TILE;
    // Warped a little by the finer noise, so the edges trail off into wisps.
    uv += (texture2D(noisetex, uv * 0.5).g - 0.5) * 0.01;
    float detail = 1.0 - smoothstep(20.0, 40.0, footprint);
    float shape = (texture2D(noisetex, uv).r + (texture2D(noisetex, uv * 4.0).g - 0.5) * 0.25 * detail);
    // Cloud Coverage moves the threshold: 0 leaves a clear sky, 2 a nearly overcast one.
    float cover = mix(0.56, 0.36, rainStrength) - (agAirMix.y - 1.0) * 0.2;
    return smoothstep(cover, cover + 0.22, shape);
}

// The colour of the soft cloud seen in direction viewDir (view space) at the point at of the layer, where it is this
// dense and a pixel spans footprint blocks. fromAbove is 1 when the eye looks down on the layer.
vec3 softLight(vec3 viewDir, vec2 at, float density, float footprint, float fromAbove) {
    // Light: how much cloud lies a little way toward the sun. Thick cloud there leaves this point in its shadow.
    vec3 l = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    vec2 toLight = normalize(l.xz + vec2(0.0001)) * 24.0;
    float shade = exp(-softCover(at + toLight, footprint) * 1.6 - density * 0.6);
    // Seen from above, it is the sunlit tops that show: little of that shade reaches them.
    shade = mix(shade, 1.0, 0.7 * fromAbove);
    // Brighter edges when looking toward the sun: thin cloud lets light through.
    float forward = pow(max(dot(viewDir, normalize(shadowLightPosition)), 0.0), 8.0) * (1.0 - density) * 2.0;

    // Clouds sit high, where the sunset light has crossed less air than the light at the ground: less reddened, and
    // still lit for a while after the sun has left the ground, glowing peach over a land already in shade.
    float h = sunHeight();
    float gold = goldenHour();
    vec3 sunLight = vec3(1.0, 0.88, 0.72) * agSunTint * agSunStrength * 2.6 * pow(sunTransmittance(h + 0.04), vec3(0.8));
    // A rose tint in the light on them at the golden hour, so they read warmer than the ground's gold.
    sunLight *= mix(vec3(1.0), vec3(1.12, 0.9, 0.95), gold);
    vec3 sun = sunLight * smoothstep(-0.05, 0.02, h) + vec3(0.05, 0.06, 0.09) * agMoonStrength * smoothstep(0.04, 0.16, -h);
    // Grey most of the blue out of the sky's light on them: blue under an orange-lit cloud reads as purple.
    vec3 skyLight = skyAmbient() * agSkyStrength;
    skyLight = mix(skyLight, vec3(dot(skyLight, vec3(0.2126, 0.7152, 0.0722))), 0.4 + 0.5 * gold);
    // Thick cloud's shaded side goes darker in the golden hour, so the lit edges stand out.
    vec3 color = sun * (shade + forward) * (1.0 - rainStrength * 0.7) + skyLight * (0.6 + 0.3 * shade) * (1.0 - 0.3 * gold);
    // The afterglow: once the sun is below the horizon its last red light still reaches the clouds, from beneath.
    // Their thick bases burn crimson and rose over a land already in dusk, most of all on the sun's side of the
    // sky, and the colour deepens as the sun sinks. The same comes before sunrise. The Afterglow option
    // (agTwilight.z) sets how strong it is.
    float sunSide = max(dot(viewDir, normalize(sunPosition)), 0.0);
    float depth = clamp(-h / 0.12, 0.0, 1.0);
    vec3 afterglow = mix(vec3(1.0, 0.5, 0.36), vec3(0.8, 0.24, 0.26), depth) * agSunTint * agSunStrength;
    // It is brief: gone by the time the sun is some four degrees down.
    float afterglowTime = smoothstep(-0.12, -0.04, h) * (1.0 - smoothstep(-0.01, 0.03, h));
    color += afterglow * afterglowTime * agTwilight.z * (0.3 + 0.7 * sunSide * sunSide) * (0.5 + 0.7 * density)
        * 0.3 * (1.0 - rainStrength);
    return color * agCloudTint;
}
#endif
