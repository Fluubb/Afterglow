#ifndef SKY_GLSL
#define SKY_GLSL
// The sine of the sun's height above the horizon: 1 overhead, 0 on the horizon, negative below it.
float sunHeight() {
    return dot(normalize(sunPosition), normalize(upPosition));
}

// 1 by day, 0 by night, smooth through dawn and dusk. The Nether and the End have no day. Full day comes as soon as
// the sun is clearly up: the low sun's own colour and the golden hour sky below make the morning, not a dimmer day.
float dayAmount() {
#if defined NETHER || defined END
    return 0.0;
#else
    return smoothstep(-0.14, 0.08, sunHeight());
#endif
}

// 1 while the sun is near the horizon around sunrise and sunset.
float duskAmount() {
#if defined NETHER || defined END
    return 0.0;
#else
    return clamp(1.0 - abs(sunHeight() - 0.05) * 5.0, 0.0, 1.0);
#endif
}

// The golden hour: 1 from just before sunrise until the sun is about a degree up, fading out by the time it is some
// twenty degrees up (and the same at sunset). Wider than duskAmount, which is the narrow band of red at the horizon.
float goldenHour() {
#if defined NETHER || defined END
    return 0.0;
#else
    float h = sunHeight();
    return smoothstep(-0.12, 0.0, h) * (1.0 - smoothstep(0.02, 0.4, h));
#endif
}

// How much of the sun's light gets through the air to the ground, per colour, against the sun overhead: the lower
// the sun, the more air its light crosses and the more blue, then green, is scattered out of it. Overhead it is
// white; a few degrees up, amber.
vec3 sunTransmittance(float h) {
    float airMass = 1.0 / (max(h, 0.0) * 0.97 + 0.03);
    return exp(-vec3(0.028, 0.1, 0.22) * (airMass - 1.0));
}

// Henyey-Greenstein phase: how much light scattered by the air goes off at an angle whose cosine is c.
float scatterPhase(float c, float g) {
    return (1.0 - g * g) / (12.566 * pow(1.0 + g * g - 2.0 * g * c, 1.5));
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

// The sun's own colour, seen through the air: whiter overhead, golden near the horizon, gone below it or in rain.
// The disc keeps more of its light than the ground gets (its core stays near white), so it blooms gold, not red.
vec3 sunDiscColor() {
#if defined NETHER || defined END
    return vec3(0.0);
#else
    float h = sunHeight();
    vec3 color = vec3(1.0, 0.88, 0.72) * agSunTint * agSunStrength * 60.0;
    color *= pow(sunTransmittance(h), vec3(0.6));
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
    float h = sunHeight();
    // Linear light: final turns these into the colours shown.
    vec3 zenith = mix(vec3(0.0015, 0.0025, 0.008), vec3(0.05, 0.16, 0.55), day);
    vec3 horizon = mix(vec3(0.005, 0.007, 0.016), vec3(0.38, 0.54, 0.80), day);
    // In the golden hour the high sky is a deep dusty slate blue with a hint of rose, the horizon a pale band that is
    // warm peach on the sun's side and dusky rose opposite it (the "belt of Venus", the reddened light the air sends
    // back from the far side of the sky): the low light has come a long way through the air and lost its blue, and the
    // deep sky against it is what makes the warm side glow.
    float gold = goldenHour();
    vec3 sunDir = normalize(sunPosition);
    float cosine = dot(viewDir, sunDir);
    float towardSun = max(cosine, 0.0);
    vec3 goldHorizon = mix(vec3(0.25, 0.18, 0.20), vec3(0.42, 0.29, 0.20), smoothstep(-0.4, 0.9, cosine));
    zenith = mix(zenith, vec3(0.034, 0.040, 0.068) * day, gold * 0.9);
    horizon = mix(horizon, goldHorizon * day, gold * 0.85);
    vec3 sky = mix(horizon, zenith, pow(up, 0.45)) * agSkyTint;
    // Around sunrise and sunset the low sky's light crosses more air, which takes the blue out of it and leaves
    // orange. Taking blue away, instead of painting orange over the blue, keeps the band between them from turning
    // purple.
    float dusk = duskAmount();
    float low = 1.0 - up;
    float path = dusk * low * low * (0.6 + 0.9 * towardSun * towardSun);
    sky *= exp(-vec3(0.0, 1.1, 3.0) * path);
    // Sunlight scattered forward by the air: a bright glow close round the sun and a wide warm one across that half
    // of the sky, both in the colour of the sun's light where it is. Low in the sky (the air is thicker toward the
    // horizon) and in the golden hour it is strong; round the high sun at noon it is a faint white haze.
    vec3 sunLight = sunTransmittance(h) * agSunTint * agSunStrength * smoothstep(-0.1, 0.02, h) * (1.0 - rainStrength);
    // The wide glow lies along the horizon and thins upward, so the deep sky overhead stays clear of it.
    float glow = scatterPhase(cosine, 0.82) * 0.4 + scatterPhase(cosine, 0.5) * 0.45 * low * low;
    sky += sunLight * vec3(1.0, 0.92, 0.88) * glow * (0.25 + 0.75 * gold) * (0.35 + 0.65 * low * low);
    // The glow around the sun's disc: a tight bright ring, reddened like the sun itself.
    sky += sunDiscColor() * (pow(towardSun, 400.0) * 0.012 + pow(towardSun, 16.0) * 0.0015);
    float grey = dot(sky, vec3(0.299, 0.587, 0.114));
    return mix(sky, vec3(grey * 0.8), rainStrength * 0.7);
#endif
}

// The light the open sky sheds on a surface. By day the colour straight up; in the golden hour the whole dome, since
// then the bright warm sky sits low round the horizon while the top is dim.
vec3 skyAmbient() {
#if defined NETHER || defined END
    return skyColor(normalize(upPosition));
#else
    vec3 upDir = normalize(upPosition);
    vec3 sunDir = normalize(sunPosition);
    // Two points a third of the way up the sky, toward the sun and away from it.
    vec3 side = normalize(sunDir - upDir * dot(sunDir, upDir) + vec3(0.0001, 0.0, 0.0));
    vec3 toward = normalize(side + upDir * 0.6);
    vec3 away = normalize(-side + upDir * 0.6);
    vec3 overhead = skyColor(upDir);
    return mix(overhead, overhead * 0.5 + (skyColor(toward) + skyColor(away)) * 0.25, goldenHour());
#endif
}
#endif
