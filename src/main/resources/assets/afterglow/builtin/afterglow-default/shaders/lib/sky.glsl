#ifndef SKY_GLSL
#define SKY_GLSL
// 1 by day, 0 by night, smooth through dawn and dusk. The Nether and the End have no day.
float dayAmount() {
#if defined NETHER || defined END
    return 0.0;
#else
    return smoothstep(-0.12, 0.2, dot(normalize(sunPosition), normalize(upPosition)));
#endif
}

// 1 while the sun is near the horizon around sunrise and sunset.
float duskAmount() {
#if defined NETHER || defined END
    return 0.0;
#else
    float h = dot(normalize(sunPosition), normalize(upPosition));
    return clamp(1.0 - abs(h - 0.05) * 5.0, 0.0, 1.0);
#endif
}

#ifdef NETHER
// The game's fog colour follows the Nether biome (crimson, warped, soul sand valley...), in linear light.
vec3 netherColor() {
    return pow(fogColor, vec3(2.2));
}
#endif

#ifdef END
const vec3 END_COLOR = vec3(0.016, 0.010, 0.026);
#endif

// The sun's own colour, seen through the air: whiter overhead, reddened near the horizon, gone below it or in rain.
vec3 sunDiscColor() {
#if defined NETHER || defined END
    return vec3(0.0);
#else
    float h = dot(normalize(sunPosition), normalize(upPosition));
    vec3 color = vec3(1.0, 0.88, 0.72) * agSunTint * agSunStrength * 60.0;
    color *= exp(-vec3(0.0, 1.1, 3.0) * duskAmount() * 0.9);
    return color * smoothstep(-0.06, 0.02, h) * (1.0 - rainStrength);
#endif
}

vec3 skyColor(vec3 viewDir) {
#if defined NETHER
    return netherColor() * agSkyTint;
#elif defined END
    return END_COLOR * agSkyTint;
#else
    float up = clamp(dot(viewDir, normalize(upPosition)), 0.0, 1.0);
    float day = dayAmount();
    // Linear light: final turns these into the colours shown.
    vec3 zenith = mix(vec3(0.0015, 0.0025, 0.008), vec3(0.05, 0.16, 0.55), day);
    vec3 horizon = mix(vec3(0.005, 0.007, 0.016), vec3(0.38, 0.54, 0.80), day);
    vec3 sky = mix(horizon, zenith, pow(up, 0.55)) * agSkyTint;
    // Around sunrise and sunset the low sky's light crosses more air, which takes the blue out of it and leaves
    // orange. Taking blue away, instead of painting orange over the blue, keeps the band between them from turning
    // purple.
    float dusk = duskAmount();
    float towardSun = max(dot(viewDir, normalize(sunPosition)), 0.0);
    float low = 1.0 - up;
    float path = dusk * low * low * (0.6 + 0.9 * towardSun * towardSun);
    sky *= exp(-vec3(0.0, 1.1, 3.0) * path);
    sky += vec3(1.0, 0.42, 0.10) * dusk * pow(towardSun, 6.0) * low * low * low * 0.9;
    // The glow around the sun: a tight bright ring and a wide faint one, reddened like the sun itself.
    sky += sunDiscColor() * (pow(towardSun, 400.0) * 0.012 + pow(towardSun, 16.0) * 0.0015);
    float grey = dot(sky, vec3(0.299, 0.587, 0.114));
    return mix(sky, vec3(grey * 0.8), rainStrength * 0.7);
#endif
}
#endif
