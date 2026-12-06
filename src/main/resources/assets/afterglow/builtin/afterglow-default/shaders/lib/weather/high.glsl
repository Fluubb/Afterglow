#ifndef WEATHER_HIGH_GLSL
#define WEATHER_HIGH_GLSL
// The day's high cloud (stage C of the weather): thin streaks combed along the wind and an even veil, far above every
// other cloud, laid over the sky where the sky itself is drawn (gbuffers_skybasic; the reflected sky in
// lib/reflect.glsl where clouds are drawn), so the clouds below are drawn over it. Not on the far edge's backdrop
// (worldEdgeColor, lib/fog.glsl, read by nearly every program): the edge lies within a few degrees of the horizon,
// where the layer has faded out. agHighCloud: x the
// streaks, y the veil (0 to 0.5 each, half the type's table; 0 at Weather Variety off, with High Cloud off, with Blocky
// clouds and in the game's rain), z the
// layer's height above the Cumulus altitude. Overworld only. No copy in the native passes: the Cumulus march draws over
// it and follows its light through the sun's strength and the twilight (agSunStrength, agTwilight).
#include "/lib/sky.glsl"
#ifndef NOISETEX_DECLARED
#define NOISETEX_DECLARED
uniform sampler2D noisetex;
#endif

#if !defined NETHER && !defined END
// Where the layer is, how far each pattern's tile reaches along and across the wind (blocks) and how fast the high
// wind carries it against the low clouds' speed.
const float HIGH_STREAK_ALONG = 200000.0;
const float HIGH_STREAK_ACROSS = 50000.0;
const float HIGH_FIBRE_ALONG = 70000.0;
const float HIGH_FIBRE_ACROSS = 9000.0;
const float HIGH_VEIL_TILE = 150000.0;
const float HIGH_WIND = 3.0;

// The high cloud seen in direction viewDir (view space): its colour, premultiplied, and how much of the sky behind it
// covers. The streaks are the shape and detail channels of noisetex stretched along Wind Direction (agClouds.z), the
// veil the broad shape alone; both thicker toward the horizon, where a ray runs longer through the layer, and faded at
// it. Lit by the sun as it is at that height (it keeps its light a little after sunset, so high cloud glows over a
// set sun), scattered forward toward it, and by the sky; under a full veil a faint ring shows 22 degrees round the sun.
vec4 highCloud(vec3 viewDir) {
    if (agHighCloud.x <= 0.0 && agHighCloud.y <= 0.0) {
        return vec4(0.0);
    }
    vec3 worldDir = mat3(gbufferModelViewInverse) * viewDir;
    float game = isnan(cloudHeight) ? 192.0 : cloudHeight;
    float above = game + agClouds.x + agHighCloud.z - cameraPosition.y;
    if (worldDir.y <= 0.0 || above <= 0.0) {
        return vec4(0.0);
    }
    float up = max(worldDir.y, 0.03);
    vec2 at = cameraPosition.xz + worldDir.xz * (above / up);
    float a = radians(agClouds.z);
    vec2 along = vec2(cos(a), sin(a));
    vec2 across = vec2(-along.y, along.x);
    // Carried toward Wind Direction, as the clouds below are (lib/clouds/common.glsl's cloudWind), faster.
    vec2 carried = at - along * 2.1 * agClouds.y * HIGH_WIND * afterglowWorldSeconds;
    vec2 p = vec2(dot(carried, along), dot(carried, across));
    float broad = texture2D(noisetex, p / vec2(HIGH_STREAK_ALONG, HIGH_STREAK_ACROSS)).r;
    // The fibres fade toward the horizon, where they would shrink below a pixel and shimmer.
    float fibre = mix(0.5, texture2D(noisetex, p / vec2(HIGH_FIBRE_ALONG, HIGH_FIBRE_ACROSS) + 0.37).g,
        smoothstep(0.04, 0.25, worldDir.y));
    // Streaks: where the broad shape is high, combed by the fibres; more of the sky with more streaks.
    float s = agHighCloud.x;
    float streak = smoothstep(0.75 - 0.3 * s, 1.0 - 0.2 * s, broad * 0.75 + fibre * 0.45) * s;
    // The veil: even, a little thicker and thinner with the broad shape.
    float veilShape = texture2D(noisetex, p / HIGH_VEIL_TILE + 0.71).r;
    float veil = agHighCloud.y * (0.55 + 0.45 * smoothstep(0.2, 0.8, veilShape));
    // A longer path toward the horizon; faded at it, where the layer lies thousands of blocks off.
    float path = 1.0 / mix(up, 1.0, 0.25);
    float cover = 1.0 - exp(-(streak * 0.9 + veil * 0.35) * path);
    cover *= smoothstep(0.0, 0.12, worldDir.y);
    if (cover <= 0.0) {
        return vec4(0.0);
    }
    float h = sunHeight();
    vec3 sunDir = normalize(sunPosition);
    float cosine = dot(viewDir, sunDir);
    vec3 sun = sunTransmittance(h + 0.08) * agSunTint * agSunStrength * smoothstep(-0.16, 0.0, h)
        * (1.0 - rainStrength);
    vec3 light = sun * (0.45 + 2.2 * scatterPhase(cosine, 0.7)) + skyAmbient() * 1.1;
    vec3 color = light * cover;
    // The halo: a thin ring 22 degrees round the sun in the fullest veil (a grey sheet day's 0.5), faintly red on its inside.
    float ring = acos(clamp(cosine, -1.0, 1.0)) - 0.384;
    float halo = exp(-ring * ring / 0.00012) * smoothstep(0.3, 0.5, agHighCloud.y) * cover;
    color += sun * mix(vec3(1.0), vec3(1.15, 0.95, 0.85), smoothstep(0.0, -0.012, ring)) * halo * 0.12;
    return vec4(color, cover);
}
#else
// No weather reaches the Nether or the End.
vec4 highCloud(vec3 viewDir) {
    return vec4(0.0);
}
#endif
#endif
