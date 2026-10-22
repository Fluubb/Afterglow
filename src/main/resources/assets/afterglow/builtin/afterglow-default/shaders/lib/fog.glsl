#ifndef FOG_GLSL
#define FOG_GLSL
#include "/lib/sky.glsl"

// The colour of the air seen in direction viewDir.
vec3 fogColorTo(vec3 viewDir) {
#if defined NETHER || defined END
    return skyColor(viewDir);
#else
    // Underground no sky can be seen: there the air fades to near black instead of to the daytime sky.
    float open = smoothstep(0.05, 0.6, float(eyeBrightnessSmooth.y) / 240.0);
    return mix(vec3(0.0006, 0.0007, 0.0009), skyColor(viewDir), open);
#endif
}

#if !defined NETHER && !defined END
// Dawn mist: a shallow layer of ground mist that gathers over water and low land in the last hours of the night,
// lies thickest around sunrise and burns off as the sun climbs through the morning. It is only in the morning: the
// sun is then in the east. Wet and cold places get more of it, hot dry ones little. Lit gold by the low sun, most
// toward it, and grey-blue before the sun is up. The Dawn Mist option (agTwilight2.x) sets how thick it is.
const float MIST_BASE = 62.0;
const float MIST_HEIGHT = 3.0;

vec3 applyDawnMist(vec3 color, vec3 viewPos, float d, vec3 sunlitAir) {
    float h = sunHeight();
    vec3 sunWorld = mat3(gbufferModelViewInverse) * normalize(sunPosition);
    float morning = smoothstep(-0.1, 0.1, sunWorld.x) * smoothstep(-0.4, -0.12, h) * (1.0 - smoothstep(0.15, 0.5, h));
    float strength = morning * agTwilight2.x * (1.0 - 0.8 * agHot) * (1.0 + 0.3 * agCold) * float(isEyeInWater == 0);
    if (strength <= 0.0) {
        return color;
    }
    // The mist thins upward as exp(-height / MIST_HEIGHT) above MIST_BASE: its depth along the ray in closed form.
    float y0 = max(cameraPosition.y, MIST_BASE - 1.0);
    float y1 = max(cameraPosition.y + (mat3(gbufferModelViewInverse) * viewPos).y, MIST_BASE - 1.0);
    float e0 = exp(-(y0 - MIST_BASE) / MIST_HEIGHT);
    float e1 = exp(-(y1 - MIST_BASE) / MIST_HEIGHT);
    float rise = y1 - y0;
    float column = abs(rise) < 0.01 ? d * e0 : d * MIST_HEIGHT * (e0 - e1) / rise;
    // Fades out toward the edge of the world, where the plain fog takes over and the sky lies behind.
    float amount = (1.0 - exp(-column * 0.012 * strength)) * (1.0 - smoothstep(far * 0.55, far * 0.95, d));
    // Mist takes the colour of the air around it, the low sky that way, made paler (its droplets scatter every
    // colour alike), and the sun's light scattered forward through it.
    vec3 dir = viewPos / d;
    vec3 upDir = normalize(upPosition);
    vec3 level = normalize(dir - upDir * (dot(dir, upDir) - 0.05));
    vec3 air = skyColor(level) * agSkyStrength;
    air = mix(air, vec3(dot(air, vec3(0.2126, 0.7152, 0.0722))), 0.6);
    vec3 mist = air * 0.9 + sunlitAir * (0.35 + 2.5 * scatterPhase(dot(dir, normalize(sunPosition)), 0.7));
    return mix(color, mist * agFogTint, clamp(amount, 0.0, 0.85));
}
#endif

#if !defined NETHER && !defined END
// The sun's light on the air: the low sun's colour, gone below the horizon and in rain.
vec3 airSunlight() {
    float h = sunHeight();
    return sunTransmittance(h) * agSunTint * agSunStrength * smoothstep(0.0, 0.05, h) * (1.0 - rainStrength);
}
#endif

// The colour of the haze seen in direction viewDir (view space): the air's colour, tinted by the Fog Colour options
// and the biome's mood.
vec3 hazeColorTo(vec3 viewDir) {
    vec3 fog = fogColorTo(viewDir) * agFogTint;
#if !defined NETHER && !defined END
    fog *= mix(vec3(1.0), vec3(1.15, 1.0, 0.78), agHot) * mix(vec3(1.0), vec3(0.92, 0.98, 1.08), agCold);
    // The air between here and there is lit by the low sun too: in the golden hour the haze glows with its light,
    // all round and most toward the sun, rather than greying what it covers.
    fog += airSunlight() * (0.3 + 2.0 * scatterPhase(dot(viewDir, normalize(sunPosition)), 0.6)) * goldenHour();
#endif
    return fog;
}

vec3 applyFog(vec3 color, vec3 viewPos) {
    float d = length(viewPos);
#if defined NETHER
    float density = agFogDensity * 0.008;
#elif defined END
    float density = agFogDensity * 0.004;
#else
    // Hot, dry places have a warm dusty haze; cold ones clear, crisp air.
    float density = agFogDensity * (0.0008 + 0.008 * rainStrength) * (1.0 + 0.4 * agHot - 0.3 * agCold);
#endif
    float amount = 1.0 - exp(-d * density);
#if !defined NETHER && !defined END
    // Aerial haze, growing with the square of the distance as Complementary Reimagined's does, and closer in at short
    // render distances: far hills soften into the air instead of showing every block side and plant on them.
    // In the golden hour it thins (by the Haze Clearing option, agTwilight2.z) looking away from the sun, so the low
    // light can rake across far hillsides; looking toward the sun it stays, and glows with the sun's light below.
    float awayFromSun = 1.0 - smoothstep(-0.2, 0.7, dot(viewPos / d, normalize(sunPosition)));
    float reach = d * 0.0055 * agFogDensity * max(1.0, 192.0 / max(far, 1.0)) * (1.0 + 0.4 * agHot - 0.3 * agCold)
        * (1.0 - agTwilight2.z * goldenHour() * awayFromSun);
    amount = max(amount, 1.0 - exp(-reach * reach));
#endif
    amount = max(amount, smoothstep(far * 0.72, far, d));
    vec3 fog = hazeColorTo(viewPos / d);
#if !defined NETHER && !defined END
    color = mix(color, fog, clamp(amount, 0.0, 1.0));
    return applyDawnMist(color, viewPos, d, airSunlight());
#else
    return mix(color, fog, clamp(amount, 0.0, 1.0));
#endif
}
#endif
