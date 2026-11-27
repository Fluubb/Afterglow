#ifndef FOG_GLSL
#define FOG_GLSL
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/fog.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.
#include "/lib/sky.glsl"

// How open to the sky the air between the eye and a surface is, 0 underground to 1 outdoors: the more open of the
// air at the eye and at the surface (its sky light, 0 to 1; below 0 when not known). From inside a cave, the lit
// valley seen through its mouth still fades into the daytime air; from outside, a cave seen from the open is behind
// open air too. Only where both are closed in does the air fade to near black.
float fogOpen(float skyLight) {
    float eye = smoothstep(0.05, 0.6, float(eyeBrightnessSmooth.y) / 240.0);
    return skyLight < 0.0 ? eye : max(eye, smoothstep(0.05, 0.6, skyLight));
}

// The colour of the air seen in direction viewDir, as open to the sky as open says.
vec3 fogColorTo(vec3 viewDir, float open) {
#if defined NETHER || defined END
    return skyColor(viewDir);
#else
    // Underground no sky can be seen: there the air fades to near black instead of to the daytime sky.
    return mix(vec3(0.0006, 0.0007, 0.0009), skyColor(viewDir), open);
#endif
}

vec3 fogColorTo(vec3 viewDir) {
    return fogColorTo(viewDir, fogOpen(-1.0));
}

#if !defined NETHER && !defined END
// A soft, slowly drifting pattern (0 to 1) laid on the mist, so it lies in patches and banks rather than as an even
// film: smooth value noise at two scales, carried along by the wind the clouds move with (the Wind Direction option,
// agClouds.z).
float fogHash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float fogNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(fogHash(i), fogHash(i + vec2(1.0, 0.0)), u.x), mix(fogHash(i + vec2(0.0, 1.0)), fogHash(i + 1.0), u.x),
        u.y);
}

float fogPatches(vec2 world) {
    float a = radians(agClouds.z);
    vec2 drift = vec2(cos(a), sin(a)) * frameTimeCounter * 0.6 * max(agClouds.y, 0.2);
    vec2 p = (world - drift) / 48.0;
    return fogNoise(p) * 0.65 + fogNoise(p * 2.7 + 5.3) * 0.35;
}

// Ground mist: a shallow layer that gathers over water and low land. It is thickest in the last hours of the night
// and around sunrise, burning off as the sun climbs through the morning (the sun is then in the east); in cold or wet
// places some gathers again in the evening as the land cools; and after rain, while the ground is still wet, it
// rises for a while. Wet and cold places get more of it, hot dry ones little. Lit gold by the low sun, most toward
// it, and grey-blue before the sun is up. The Dawn Mist option (agTwilight2.x) sets how thick it is.
const float MIST_BASE = 62.0;
const float MIST_HEIGHT = 3.0;

vec3 applyDawnMistWorld(vec3 color, vec3 viewPos, vec3 worldRay, float d, vec3 sunlitAir) {
    float h = sunHeight();
    vec3 sunWorld = mat3(gbufferModelViewInverse) * normalize(sunPosition);
    float morning = smoothstep(-0.1, 0.1, sunWorld.x) * smoothstep(-0.4, -0.12, h) * (1.0 - smoothstep(0.15, 0.5, h));
    float evening = smoothstep(-0.1, 0.1, -sunWorld.x) * smoothstep(-0.25, 0.0, h) * (1.0 - smoothstep(0.1, 0.3, h))
        * (0.25 + 0.5 * agCold);
    // The ground drying after rain: wetness eases away over half a minute or so after the rain stops.
    float drying = clamp(wetness - rainStrength, 0.0, 1.0) * 0.6;
    float strength = max(max(morning, evening), drying) * agTwilight2.x * (1.0 - 0.8 * agHot) * (1.0 + 0.3 * agCold)
        * float(isEyeInWater == 0);
    if (strength <= 0.0) {
        return color;
    }
    // The mist thins upward as exp(-height / MIST_HEIGHT) above MIST_BASE: its depth along the ray in closed form.
    float y0 = max(cameraPosition.y, MIST_BASE - 1.0);
    float y1 = max(cameraPosition.y + worldRay.y, MIST_BASE - 1.0);
    float e0 = exp(-(y0 - MIST_BASE) / MIST_HEIGHT);
    float e1 = exp(-(y1 - MIST_BASE) / MIST_HEIGHT);
    float rise = y1 - y0;
    float column = abs(rise) < 0.01 ? d * e0 : d * MIST_HEIGHT * (e0 - e1) / rise;
    // In banks and patches where it lies: the pattern taken where the ray reaches the ground, or 96 blocks along a
    // longer one.
    column *= 0.35 + 1.3 * fogPatches(cameraPosition.xz + worldRay.xz * min(1.0, 96.0 / max(d, 1.0)));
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

vec3 applyDawnMist(vec3 color, vec3 viewPos, float d, vec3 sunlitAir) {
    return applyDawnMistWorld(color, viewPos, mat3(gbufferModelViewInverse) * viewPos, d, sunlitAir);
}
#endif

#if !defined NETHER && !defined END
// The sun's light on the air: the low sun's colour, gone below the horizon and in rain.
vec3 airSunlight() {
    float h = sunHeight();
    return sunTransmittance(h) * agSunTint * agSunStrength * smoothstep(0.0, 0.05, h) * (1.0 - rainStrength);
}
#endif

// The colour of the haze seen in direction viewDir (view space) given precomputed skyColor(viewDir) when outdoors.
vec3 hazeColorFromSky(vec3 viewDir, float open, vec3 rawSky) {
#if defined NETHER || defined END
    vec3 fog = rawSky * agFogTint;
#else
    vec3 fog = mix(vec3(0.0006, 0.0007, 0.0009), rawSky, open) * agFogTint;
    fog *= mix(vec3(1.0), vec3(1.15, 1.0, 0.78), agHot) * mix(vec3(1.0), vec3(0.92, 0.98, 1.08), agCold) * agFogMood.yzw;
    // Rain fog is a dull grey, darker than the clear day's haze: the clouds overhead take the light out of it.
    fog = mix(fog, vec3(dot(fog, vec3(0.2126, 0.7152, 0.0722))) * 0.7, rainStrength * 0.6);
    // The air between here and there is lit by the low sun too: in the golden hour the haze glows with its light,
    // all round and most toward the sun, rather than greying what it covers.
    fog += airSunlight() * (0.3 + 2.0 * scatterPhase(dot(viewDir, normalize(sunPosition)), 0.6)) * goldenHour() * open;
#endif
    return fog;
}

// The colour of the haze seen in direction viewDir (view space): the air's colour, tinted by the Fog Colour options
// and the biome's mood. open is how open to the sky the air is (fogOpen).
vec3 hazeColorTo(vec3 viewDir, float open) {
    return hazeColorFromSky(viewDir, open, skyColor(viewDir));
}

vec3 hazeColorTo(vec3 viewDir) {
    return hazeColorTo(viewDir, fogOpen(-1.0));
}

#if !defined NETHER && !defined END
// The haze is thickest low down and thins with height, as exp(-height / HAZE_HEIGHT) above HAZE_BASE: hilltops and
// mountains stand clear above hazy valleys, and from high up the land below lies under a layer of it. This is the
// mean thickness along a ray (worldRay, world space, from the eye) against the thickness at HAZE_BASE, in closed
// form; never below HAZE_FLOOR, so the far distance always keeps some haze.
const float HAZE_BASE = 63.0;
const float HAZE_HEIGHT = 56.0;
const float HAZE_FLOOR = 0.3;

float hazeHeightShare(vec3 worldRay) {
    float y0 = max(cameraPosition.y, HAZE_BASE);
    float y1 = max(cameraPosition.y + worldRay.y, HAZE_BASE);
    float e0 = exp(-(y0 - HAZE_BASE) / HAZE_HEIGHT);
    float e1 = exp(-(y1 - HAZE_BASE) / HAZE_HEIGHT);
    float rise = y1 - y0;
    float mean = abs(rise) < 0.01 ? e0 : HAZE_HEIGHT * (e0 - e1) / rise;
    return mix(HAZE_FLOOR, 1.0, mean);
}
#endif

// How much of what lies at viewPos the air's haze covers, 0 to 1, short of the edge of the loaded world (the mist
// laid over it later not counted). The clouds take this too, so they fade into the distance as the land does.
float hazeAmountWorld(vec3 viewPos, vec3 worldRay, float d) {
#if defined NETHER
    // The day's weather does not reach the Nether or the End: its scale on the haze (agWeather.w) comes back out.
    float density = agFogDensity / agWeather.w * 0.008;
#elif defined END
    float density = agFogDensity / agWeather.w * 0.004;
#else
    float height = hazeHeightShare(worldRay);
    // Hot, dry places have a warm dusty haze; cold ones clear, crisp air; swamps a green-grey mist, jungles a damp
    // haze and dark woods a dim one (agFogMood).
    float density = agFogDensity * (0.0008 + 0.008 * rainStrength) * (1.0 + 0.4 * agHot - 0.3 * agCold) * height
        * agFogMood.x;
#endif
    float amount = 1.0 - exp(-d * density);
#if !defined NETHER && !defined END
    // Aerial haze, growing with the square of the distance as Complementary Reimagined's does, and closer in at short
    // render distances: far hills soften into the air instead of showing every block side and plant on them.
    // In the golden hour it thins (by the Haze Clearing option, agTwilight2.z) looking away from the sun, so the low
    // light can rake across far hillsides; looking toward the sun it stays, and glows with the sun's light below.
    float awayFromSun = 1.0 - smoothstep(-0.2, 0.7, dot(viewPos / d, normalize(sunPosition)));
    float reach = d * 0.0055 * agFogDensity * max(1.0, 192.0 / max(far, 1.0)) * (1.0 + 0.4 * agHot - 0.3 * agCold)
        * (1.0 - agTwilight2.z * goldenHour() * awayFromSun) * sqrt(height * agFogMood.x);
    amount = max(amount, 1.0 - exp(-reach * reach));
#endif
    return amount;
}

float hazeAmount(vec3 viewPos) {
    return hazeAmountWorld(viewPos, mat3(gbufferModelViewInverse) * viewPos, length(viewPos));
}

// How far into the fade at the edge of the loaded world what lies along worldRay (world space, from the eye) is, 0
// to 1. The game loads chunks in a cylinder round the player, so the edge is measured across the ground, and a cliff
// seen far above or below is not faded as if it were further off.
float worldEdgeFade(vec3 worldRay) {
    return smoothstep(far * 0.72, far, length(worldRay.xz));
}

#if !defined NETHER && !defined END
// How far the haze over land leans toward the clouds behind it (deferred2's cloudsBehindLand): 0 not at all, 1 by
// the haze's own share again.
const float CLOUD_BACKDROP_HAZE = 1.0;

// How much the haze in front of land at viewPos (worldRay in world space, d blocks away) leans toward the clouds
// behind it, beside the edge fade (edge, worldEdgeFade): the haze's share squared, so near land keeps its outline and
// the shapes behind never show through it. Copied line for line into Afterglow's cloudmarch pass (fog.slang).
float backdropHazeLean(vec3 viewPos, vec3 worldRay, float d, float edge) {
    float haze = clamp(hazeAmountWorld(viewPos, worldRay, d), 0.0, 1.0);
    return (1.0 - edge) * haze * haze * CLOUD_BACKDROP_HAZE;
}
#endif

// How much of what lies at viewPos the haze covers, 0 to 1 (the mist laid over it later not counted).
float fogAmountWorld(vec3 viewPos, vec3 worldRay, float d) {
    return max(hazeAmountWorld(viewPos, worldRay, d), worldEdgeFade(worldRay));
}

float fogAmount(vec3 viewPos) {
    return fogAmountWorld(viewPos, mat3(gbufferModelViewInverse) * viewPos, length(viewPos));
}

#ifdef HORIZON
#include "/lib/horizon.glsl"
#endif

#if !defined NETHER && !defined END
// What the edge of the loaded world fades into in direction viewDir (view space; worldDir the same in world space):
// what is drawn behind it there, so the last land melts into what lies beside it rather than into the haze's colour
// (darker than the sky in rain, brighter in the golden hour), which would leave its outline. That is the sky as
// gbuffers_skybasic draws it, sun included, and with the Far Horizon, below that surface's edge, the far surface over
// it as deferred2 lays it on the sky (lib/horizon.glsl; not from under water, as there). deferred2 then lays the
// clouds that lie behind the land over it (cloudsBehindLand). Near black where the air is closed in, as the haze is.
vec3 worldEdgeColor(vec3 viewDir, vec3 worldDir, float open) {
    vec3 behind = skyColor(viewDir) * agSkyStrength + sunDiscColor() * sunShape(viewDir);
#ifdef HORIZON
    float cover = horizonCover(worldDir) * float(isEyeInWater == 0);
    if (cover > 0.0) {
        behind = mix(behind, horizonColor(viewDir, worldDir, hazeColorTo(viewDir)), cover);
    }
#endif
    return mix(vec3(0.0006, 0.0007, 0.0009), behind, open);
}
#endif

// skyLight (0 to 1) is the surface's own sky light, which says whether the air near it is open to the sky; the
// two-argument form goes by the eye's alone.
vec3 applyFog(vec3 color, vec3 viewPos, float skyLight) {
    float d = length(viewPos);
    vec3 worldRay = mat3(gbufferModelViewInverse) * viewPos;
#if !defined NETHER && !defined END
    // The haze and the mist in the air in front, then the fade at the edge of the loaded world into what lies behind.
    float open = fogOpen(skyLight);
    color = mix(color, hazeColorTo(viewPos / d, open), clamp(hazeAmountWorld(viewPos, worldRay, d), 0.0, 1.0));
    color = applyDawnMistWorld(color, viewPos, worldRay, d, airSunlight());
    return mix(color, worldEdgeColor(viewPos / d, worldRay / d, open), worldEdgeFade(worldRay));
#else
    float amount = fogAmountWorld(viewPos, worldRay, d);
    vec3 fog = hazeColorTo(viewPos / d, fogOpen(skyLight));
    return mix(color, fog, clamp(amount, 0.0, 1.0));
#endif
}

vec3 applyFog(vec3 color, vec3 viewPos) {
    return applyFog(color, viewPos, -1.0);
}
#endif
