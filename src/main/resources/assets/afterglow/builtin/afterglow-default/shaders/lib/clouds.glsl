#ifndef CLOUDS_GLSL
#define CLOUDS_GLSL
#include "/lib/sky.glsl"
// Afterglow's clouds: one layer at the game's cloud height, shaped by layered noise drifting with the wind and lit
// by how much cloud lies between each point and the sun. Drawn where the sky shows.

float cloudHash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float cloudNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(cloudHash(i), cloudHash(i + vec2(1.0, 0.0)), f.x),
        mix(cloudHash(i + vec2(0.0, 1.0)), cloudHash(i + vec2(1.0, 1.0)), f.x), f.y);
}

// Four octaves, each turned a little so their grids do not line up.
float cloudShape(vec2 p) {
    const mat2 TURN = mat2(1.6, 1.2, -1.2, 1.6);
    float sum = 0.0;
    float amplitude = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += cloudNoise(p) * amplitude;
        p = TURN * p;
        amplitude *= 0.5;
    }
    return sum / 0.9375;
}

// How much cloud there is at a point of the layer: 0 in clear sky, 1 in the thick of a cloud.
float cloudDensity(vec2 worldXZ) {
    vec2 p = (worldXZ + frameTimeCounter * vec2(2.0, 0.7)) * 0.0035;
    // Cloud Coverage moves the threshold: 0 leaves a clear sky, 2 a nearly overcast one.
    float cover = mix(0.56, 0.36, rainStrength) - (agAirMix.y - 1.0) * 0.2;
    return smoothstep(cover, cover + 0.22, cloudShape(p));
}

// The clouds seen in a direction (view space): their colour, already multiplied by how much they cover, and that
// cover in alpha. Blend as sky * (1 - alpha) + rgb.
vec4 cloudsTo(vec3 viewDir) {
#if defined NETHER || defined END
    return vec4(0.0);
#else
    vec3 dir = mat3(gbufferModelViewInverse) * viewDir;
    float height = cloudHeight - cameraPosition.y;
    if (dir.y < 0.01 || height <= 0.0) {
        return vec4(0.0);
    }
    float distance = height / dir.y;
    vec2 at = cameraPosition.xz + dir.xz * distance;
    float density = cloudDensity(at);
    if (density <= 0.0) {
        return vec4(0.0);
    }
    // Light: how much cloud lies a little way toward the sun. Thick cloud there leaves this point in its shadow.
    vec3 l = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    vec2 toLight = normalize(l.xz + vec2(0.0001)) * 24.0;
    float shade = exp(-cloudDensity(at + toLight) * 1.6 - density * 0.6);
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
    vec3 afterglow = mix(vec3(1.0, 0.45, 0.32), vec3(0.85, 0.16, 0.22), depth) * agSunTint * agSunStrength;
    // It is brief: gone by the time the sun is some five degrees down.
    float afterglowTime = smoothstep(-0.15, -0.06, h) * (1.0 - smoothstep(-0.01, 0.03, h));
    color += afterglow * afterglowTime * agTwilight.z * (0.3 + 0.7 * sunSide * sunSide) * (0.5 + 0.7 * density)
        * 0.4 * (1.0 - rainStrength);
    // Far clouds sink into the haze at the horizon.
    float alpha = density * exp(-distance * 0.00045) * smoothstep(0.01, 0.08, dir.y);
    return vec4(color * alpha, alpha);
#endif
}
#endif
