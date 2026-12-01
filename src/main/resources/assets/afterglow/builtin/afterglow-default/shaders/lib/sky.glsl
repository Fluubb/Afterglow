#ifndef SKY_GLSL
#define SKY_GLSL
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/sky.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.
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

// The golden hour: 1 from just before sunrise until the sun is a few degrees up, fading out by the time it is some
// thirty degrees up (and the same at sunset). Wider than duskAmount, which is the narrow band of red at the horizon.
// The Golden Hour option (agTwilight.x) scales it: 0 takes the golden hour look away, above 1 it lasts longer.
float goldenHour() {
#if defined NETHER || defined END
    return 0.0;
#else
    float h = sunHeight();
    return min(smoothstep(-0.12, 0.0, h) * (1.0 - smoothstep(0.05, 0.55, h)) * agTwilight.x, 1.0);
#endif
}

// Twilight proper: from the sun just setting until it is some ten degrees down (and the same before sunrise), when
// the sky opposite it shows the earth's shadow and the afterglow lights clouds from below.
float twilightAmount() {
#if defined NETHER || defined END
    return 0.0;
#else
    float h = sunHeight();
    return smoothstep(-0.2, -0.1, h) * (1.0 - smoothstep(-0.01, 0.03, h));
#endif
}

// How much of the sun's light gets through the air to the ground, per colour, against the sun overhead: the lower
// the sun, the more air its light crosses and the more blue, then green, is scattered out of it. Overhead it is
// white; a few degrees up, amber. The Air Warmth option (agTwilight2.w) scales how much the air takes out.
// Through the middle of the golden hour, with the sun some five to twenty degrees up, the air alone leaves it a pale
// gold; a warm amber is laid over it there, so a late afternoon reads as golden and not merely low.
vec3 sunTransmittance(float h) {
    float airMass = 1.0 / (max(h, 0.0) * 0.97 + 0.03);
    vec3 through = exp(-vec3(0.028, 0.1, 0.22) * agTwilight2.w * (airMass - 1.0));
    float warmth = goldenHour() * smoothstep(0.03, 0.15, h) * 0.7;
    return through * mix(vec3(1.0), vec3(1.05, 0.84, 0.6), warmth);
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
    // In the golden hour the high sky is a soft dusty lavender-rose, the horizon a pale band that is warm peach on the
    // sun's side and dusky rose opposite it (the "belt of Venus", the reddened light the air sends back from the far
    // side of the sky): the low light has come a long way through the air and lost its blue.
    float gold = goldenHour();
    vec3 sunDir = normalize(sunPosition);
    float cosine = dot(viewDir, sunDir);
    float towardSun = max(cosine, 0.0);
    vec3 goldHorizon = mix(vec3(0.30, 0.22, 0.25), vec3(0.62, 0.38, 0.19), smoothstep(-0.4, 0.9, cosine));
    zenith = mix(zenith, vec3(0.07, 0.064, 0.098) * day, gold * 0.9);
    horizon = mix(horizon, goldHorizon * day, gold);
    vec3 sky = mix(horizon, zenith, pow(up, 0.45)) * agSkyTint;
    // After sunset (and before sunrise) the sky opposite the sun shows the earth's own shadow cast on the air: a
    // dark blue band along the horizon that rises as the sun sinks, with the belt of Venus lying on top of it as a
    // band of rose. The Twilight Bands option (agTwilight.y) sets how strong both are.
    float bands = twilightAmount() * agTwilight.y * smoothstep(0.0, 0.7, -cosine);
    float shadowTop = 0.02 + max(-h, 0.0) * 1.3;
    float earthShadow = 1.0 - smoothstep(shadowTop - 0.04, shadowTop + 0.01, up);
    float belt = smoothstep(shadowTop - 0.02, shadowTop + 0.02, up) * (1.0 - smoothstep(shadowTop + 0.05, shadowTop + 0.2, up));
    sky *= mix(vec3(1.0), vec3(0.34, 0.43, 0.74), clamp(earthShadow * bands, 0.0, 1.0));
    sky *= mix(vec3(1.0), vec3(1.7, 1.12, 1.3), clamp(belt * bands, 0.0, 1.5));
    // Around sunrise and sunset the low sky's light crosses more air, which takes the blue out of it and leaves
    // orange. Taking blue away, instead of painting orange over the blue, keeps the band between them from turning
    // purple. Through the golden hour too, more gently, so the low sky (and the haze, which takes its colour) is
    // warm rather than grey.
    float dusk = duskAmount();
    float low = 1.0 - up;
    float path = max(dusk, 0.5 * gold) * low * low * (0.6 + 0.9 * towardSun * towardSun);
    sky *= exp(-vec3(0.0, 1.1, 3.0) * path);
    // Sunlight scattered forward by the air: a bright glow close round the sun and a wide warm one across that half
    // of the sky, both in the colour of the sun's light where it is. Low in the sky (the air is thicker toward the
    // horizon) and in the golden hour it is strong; round the high sun at noon it is a faint white haze.
    vec3 trans = sunTransmittance(h);
    vec3 sunLight = trans * agSunTint * agSunStrength * smoothstep(-0.1, 0.02, h) * (1.0 - rainStrength);
    // The wide glow lies along the horizon and thins upward, so the deep sky overhead stays clear of it.
    float glow = scatterPhase(cosine, 0.82) * 0.55 + scatterPhase(cosine, 0.5) * 0.5 * low * low;
    sky += sunLight * vec3(1.0, 0.92, 0.88) * glow * (0.25 + 0.75 * gold) * (0.35 + 0.65 * low * low);
    // The twilight arch: once the sun is down, the glow it leaves low along the horizon where it went, orange at the
    // bottom fading up into the blue, narrowing and dimming as the sun sinks and gone some twelve degrees down (the
    // same before sunrise). Part of the Twilight Bands option (agTwilight.y).
    vec3 upNorm = normalize(upPosition);
    vec3 flatView = normalize(viewDir - upNorm * dot(viewDir, upNorm) + vec3(0.0001, 0.0, 0.0));
    vec3 flatSun = normalize(sunDir - upNorm * dot(sunDir, upNorm) + vec3(0.0001, 0.0, 0.0));
    float below = max(-h, 0.0);
    float archTime = smoothstep(0.0, 0.03, below) * (1.0 - smoothstep(0.06, 0.21, below));
    float spread = pow(max(dot(flatView, flatSun), 0.0), mix(2.0, 6.0, below / 0.2));
    float archHeight = 0.05 + 0.1 * (1.0 - below / 0.2);
    vec3 archColor = mix(vec3(1.0, 0.36, 0.08), vec3(1.0, 0.62, 0.32), clamp(up / archHeight, 0.0, 1.0));
    sky += archColor * 0.16 * archTime * spread * exp(-up / archHeight) * agTwilight.y * (1.0 - rainStrength);
    // The glow around the sun's disc: a tight bright ring, reddened like the sun itself.
    float t2 = towardSun * towardSun;
    float t4 = t2 * t2;
    float t8 = t4 * t4;
    float t16 = t8 * t8;
    vec3 disc = vec3(1.0, 0.88, 0.72) * agSunTint * agSunStrength * 60.0 * pow(trans, vec3(0.6))
        * smoothstep(-0.06, 0.02, h) * (1.0 - rainStrength);
    sky += disc * (pow(towardSun, 400.0) * 0.012 + t16 * 0.0015);
    float grey = dot(sky, vec3(0.299, 0.587, 0.114));
    // The day's weather (agSkyWeather, from the type and the air's memory; all 0 at Weather Variety off): a deeper blue
    // in the clear air after rain, a grey sky under a cloudy type, a milky one in haze and dust, most toward the
    // horizon.
    sky *= vec3(1.0) - agSkyWeather.y * vec3(0.45, 0.25, 0.0);
    sky = mix(sky, vec3(grey * 0.85), agSkyWeather.x);
    sky = mix(sky, vec3(grey) * vec3(1.06, 1.03, 0.98), agSkyWeather.z * (0.35 + 0.65 * low));
    return mix(sky, vec3(grey * 0.8), rainStrength * 0.7);
#endif
}

#if !defined NETHER && !defined END
// The sky turns about the axis square to the sun's path, which runs from due east (world x) through where the sun
// stands at noon to due west. This is that noon direction in world space, found from the sun now (sunW, world
// space): its height and its tilt toward north or south.
vec3 noonDirection(vec3 sunW) {
    vec2 tilt = sunW.yz * sign(sunW.y);
    return length(tilt) > 0.001 ? vec3(0.0, normalize(tilt)) : vec3(0.0, 1.0, 0.0);
}

#if SUN_SHAPE == 2
// The game's own sun texture (customTexture in shaders.properties): an 8-texel square inside a dim stepped glow.
uniform sampler2D afterglowSun;
#endif

// How big the sun looks: larger near the horizon, as the eye sees it there, up to about one and a half times its
// size overhead, shrinking back by the time it is some thirty degrees up.
float sunScale() {
    return mix(1.45, 1.0, smoothstep(0.0, 0.5, max(sunHeight(), 0.0)));
}

// Where viewDir (view space) meets the plane facing the sun, in the sun square's own two directions (in tangent
// units: 0.1 is about six degrees). Square: its sides along the sun's path and across it, as the game's own sun has
// them; Vanilla+: upright, its sides level with the horizon whatever the tilt of the path. Either is then turned by
// the Sun Tilt option. False on the far side of the sky.
bool sunPlane(vec3 viewDir, out vec2 t) {
    vec3 w = mat3(gbufferModelViewInverse) * viewDir;
    vec3 sunW = normalize(mat3(gbufferModelViewInverse) * sunPosition);
    float facing = dot(w, sunW);
    t = vec2(0.0);
    if (facing <= 0.0) {
        return false;
    }
#if SUN_SHAPE == 2
    // Straight overhead, where level has no meaning, it keeps a fixed turn.
    vec3 first = cross(sunW, vec3(0.0, 1.0, 0.0));
    first = length(first) > 0.02 ? normalize(first) : vec3(0.0, 0.0, 1.0);
#else
    vec3 first = cross(vec3(1.0, 0.0, 0.0), noonDirection(sunW));
#endif
    vec3 second = cross(first, sunW);
    t = vec2(dot(w, first), dot(w, second)) / facing;
    float tilt = radians(float(SUN_TILT));
    t = mat2(cos(tilt), sin(tilt), -sin(tilt), cos(tilt)) * t;
    return true;
}

// A square's "radius" through t with its corners very slightly rounded: a plain max(|x|, |y|) has a crease along
// each diagonal, and a glow made from it shows lines running out from the corners.
float roundedSquare(vec2 t) {
    vec2 a = abs(t);
    return pow(pow(a.x, 6.0) + pow(a.y, 6.0), 1.0 / 6.0);
}

// The sun in direction viewDir (view space), as a colour to multiply its own colour (sunDiscColor) by: the disc or
// square, and a soft glow round it that falls away smoothly, with no bands or lines in it. Used for the sky and for
// everything that reflects it (water, puddles), so they show the same sun. Edges are one pixel soft at any
// resolution, so they hold still under TAAU's jitter.
//   Square (SUN_SHAPE 1): a square core about three degrees across.
//   Vanilla+ (SUN_SHAPE 2): the game's own sun texture at the game's own size, dimmed so the picture's tone curve
//   keeps its yellow rim and stepped glow instead of clipping it to white.
//   Round (SUN_SHAPE 0): a round disc about four degrees across.
vec3 sunShape(vec3 viewDir) {
    float pixel = 2.0 / (gbufferProjection[1][1] * viewHeight);
    float scale = sunScale();
    // The glow is a little stronger while the sun is low, where the golden hour's own glow round it would hide it.
    float low = 1.0 + goldenHour();
#if SUN_SHAPE == 0
    float angle = acos(clamp(dot(viewDir, normalize(sunPosition)), -1.0, 1.0));
    float radius = 0.0385 * scale;
    float cover = 1.0 - smoothstep(radius - pixel * 0.5, radius + pixel * 0.5, angle);
    return vec3(cover * (0.6 + 0.4 * (1.0 - smoothstep(radius * 0.3, radius, angle))));
#else
    vec2 t;
    if (!sunPlane(viewDir, t)) {
        return vec3(0.0);
    }
    float r = roundedSquare(t);
#if SUN_SHAPE == 1
    float core = 0.028 * scale;
    float cover = 1.0 - smoothstep(core - pixel * 0.5, core + pixel * 0.5, r);
    cover *= 0.8 + 0.2 * (1.0 - smoothstep(core * 0.5, core, r));
    float beyond = max(r - core, 0.0);
    float glow = 0.014 * exp(-beyond / (0.022 * scale)) + 0.003 * exp(-beyond / (0.07 * scale));
    return vec3(cover + glow * low * (1.0 - cover));
#else
    vec3 sun = vec3(0.0);
    vec2 uv = t / (0.6 * scale) + 0.5;
    if (all(greaterThanEqual(uv, vec2(0.0))) && all(lessThanEqual(uv, vec2(1.0)))) {
        sun = pow(texture2D(afterglowSun, uv).rgb, vec3(2.2)) * 0.08;
    }
    // The texture's square sits within 0.075 of its centre (eight of its 32 texels across a quad 0.6 wide).
    float beyond = max(r - 0.075 * scale, 0.0);
    float glow = 0.004 * exp(-beyond / (0.08 * scale)) + 0.0012 * exp(-beyond / (0.22 * scale));
    return sun + vec3(glow * low);
#endif
#endif
}

// Afterglow's own stars, in place of the game's: those are quads smaller than a pixel, which the jittered frames of
// TAAU catch in some frames and miss in others, so they blink. These are soft points about a pixel across
// whatever the resolution, fixed on the sky as it turns with the sun, most faint and a few bright, white with a
// little blue or warmth. viewDir is in view space. 0 by day; they fade in as the sky darkens.
vec3 starField(vec3 viewDir) {
    // They come out as the sky darkens, from the sun a couple of degrees down until it is some eleven down.
    float fade = 1.0 - smoothstep(-0.2, -0.04, sunHeight());
    if (fade <= 0.0) {
        return vec3(0.0);
    }
    // e1 is east, e2 the sun at noon, e3 the axis the sky turns about.
    vec3 w = mat3(gbufferModelViewInverse) * viewDir;
    vec3 sunW = normalize(mat3(gbufferModelViewInverse) * sunPosition);
    vec3 e1 = vec3(1.0, 0.0, 0.0);
    vec3 e2 = noonDirection(sunW);
    vec3 e3 = cross(e1, e2);
    float c = dot(sunW, e1);
    float s = dot(sunW, e2);
    float a = dot(w, e1);
    float b = dot(w, e2);
    // The view direction on the turning sky: stars keep their places as it turns.
    vec3 celestial = vec3(a * c + b * s, b * c - a * s, dot(w, e3));

    const float CELLS = 70.0;
    vec3 p = celestial * CELLS;
    vec3 cell = floor(p);
    vec3 seed = fract(sin(vec3(dot(cell, vec3(127.1, 311.7, 74.7)), dot(cell, vec3(269.5, 183.3, 246.1)),
        dot(cell, vec3(113.5, 271.9, 124.6)))) * 43758.5453);
    if (seed.x > 0.022) {
        return vec3(0.0);
    }
    // The star sits well inside its cell, on the sphere, so no cell needs its neighbours' stars.
    vec3 centre = normalize(cell + 0.25 + 0.5 * seed) * CELLS;
    // One pixel's width as an angle, then in cells: the star is a soft point that size, steady under jitter.
    float pixel = 2.0 / (gbufferProjection[1][1] * viewHeight) * CELLS;
    float sigma = 0.6 * pixel;
    float d = length(p - centre);
    float point = exp(-d * d / (2.0 * sigma * sigma));
    float brightness = 0.06 + 0.94 * pow(seed.y, 9.0);
    vec3 tint = mix(vec3(0.75, 0.85, 1.0), vec3(1.0, 0.88, 0.72), seed.z);
    tint = mix(vec3(1.0), tint, 0.6);
    // A slow, gentle shimmer, the air above, never a blink.
    float shimmer = 0.9 + 0.1 * sin(frameTimeCounter * (0.7 + 1.3 * seed.z) + seed.y * 40.0);
    return tint * point * brightness * shimmer * 0.9 * fade * (1.0 - rainStrength);
}
#endif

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
// The sun as seen in direction dir (view space), for what reflects the sky: the same disc or square and glow as
// gbuffers_skybasic draws, so a still lake or a puddle shows the sun itself and not only its glint. None in the
// Nether and the End.
vec3 sunSeen(vec3 dir) {
#if defined NETHER || defined END
    return vec3(0.0);
#else
    return sunDiscColor() * sunShape(dir);
#endif
}
#endif
