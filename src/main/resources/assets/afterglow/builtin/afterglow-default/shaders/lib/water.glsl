#ifndef WATER_GLSL
#define WATER_GLSL
// Moving waves: three layers of smooth noise at different scales, so no pattern repeats. The widest runs before the
// wind the clouds move with (the Wind Direction option), its crests drawn out across it; the smaller ones drift
// their own ways as well as with it. waterSlope gives the surface's world-space slope (dh/dx, dh/dz). The waves calm
// with distance, where they would only shimmer, grow in the rain, and are smaller on shallow water.

float waveHash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// Value noise and its two derivatives.
vec3 waveNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    vec2 du = 6.0 * f * (1.0 - f);
    float a = waveHash(i);
    float b = waveHash(i + vec2(1.0, 0.0));
    float c = waveHash(i + vec2(0.0, 1.0));
    float d = waveHash(i + vec2(1.0, 1.0));
    float k = a - b - c + d;
    return vec3(a + (b - a) * u.x + (c - a) * u.y + k * u.x * u.y,
        du * vec2(b - a + k * u.y, c - a + k * u.x));
}

// One layer: noise at a frequency, turned by a rotation so the grids of the layers do not line up, drifting.
vec2 waveLayer(vec2 p, mat2 turn, float frequency, float amplitude, vec2 drift) {
    vec3 n = waveNoise(turn * p * frequency + drift);
    // The chain rule back through the turn and the frequency.
    return (n.yz * turn) * frequency * amplitude;
}

// Rings spreading from where raindrops land: one drop at a time in each cell of two offset grids, at a random place
// and moment. The slope of each ring points away from its centre.
vec2 rainRipples(vec2 p) {
    vec2 slope = vec2(0.0);
    for (int layer = 0; layer < 2; layer++) {
        vec2 q = p * 1.3 + float(layer) * vec2(0.37, 0.71);
        vec2 cell = floor(q);
        float seed = waveHash(cell + float(layer) * 17.0);
        vec2 centre = vec2(waveHash(cell + 3.1), waveHash(cell + 7.7)) * 0.5 + 0.25;
        vec2 d = fract(q) - centre;
        float r = length(d);
        float age = fract(frameTimeCounter * 0.8 + seed);
        float ring = r - age * 0.45;
        float wave = sin(ring * 45.0) * exp(-ring * ring * 150.0) * (1.0 - age);
        slope += d / max(r, 0.001) * wave;
    }
    return slope * 0.25;
}

// The way the wind blows, world xz: toward the Wind Direction option (agClouds.z, degrees from east toward south).
vec2 windDirection() {
    float a = radians(agClouds.z);
    return vec2(cos(a), sin(a));
}

vec2 waveSlopeAt(vec2 p, float t, float distance, float detail) {
    // The wide waves: noise read along the wind at their frequency and across it at under half that, so each crest
    // stretches out across the wind, sliding downwind.
    vec2 w = windDirection();
    vec2 across = vec2(-w.y, w.x);
    vec2 along = w * 0.34;
    across *= 0.15;
    mat2 windFrame = mat2(along.x, across.x, along.y, across.y);
    vec2 slope = waveLayer(p - w * 0.55 * t, windFrame, 1.0, 0.20, vec2(0.0));
    // The smaller the waves, the nearer they fade out: far away they are smaller than a pixel and would only
    // shimmer, and far water reads as a calm mirror.
    // The surface style sets how much the smaller layers add, and detail (under 1 where the crests carry the shape of
    // the water) turns them down further.
    float middle = (1.0 - smoothstep(48.0, 128.0, distance)) * agWaterLook.w * detail;
    if (middle > 0.0) {
        slope += waveLayer(p - w * 0.3 * t, mat2(0.28, -0.96, 0.96, 0.28), 0.85, 0.065, vec2(-0.37, 0.29) * t) * middle;
    }
    float small = (1.0 - smoothstep(16.0, 48.0, distance)) * agWaterLook.w * detail;
    if (small > 0.0) {
        slope += waveLayer(p - w * 0.2 * t, mat2(-0.5, 0.866, -0.866, -0.5), 2.1, 0.02, vec2(0.55, -0.62) * t) * small;
    }
    return slope * (1.0 + rainStrength) / (1.0 + distance * 0.025) * (1.0 - 0.6 * smoothstep(32.0, 160.0, distance));
}

// One swell running toward heading (radians, world xz from east toward south), a sine pushed through exp so its tops
// are narrow and pointed and its troughs wide and flat, as real swells are. It runs at the speed deep water gives a
// wave of its length: one of wavenumber k turns at sqrt(g k) radians a second, so the longer, the faster. bend shifts
// its phase (radians), so its crests are not ruler-straight. Adds its slope to slope and its height (0 to amplitude) to
// crest.
void addSwell(vec2 p, float t, float heading, float frequency, float amplitude, float offset, float bend,
        inout vec2 slope, inout float crest) {
    vec2 d = vec2(cos(heading), sin(heading));
    float x = dot(d, p) * frequency - t * sqrt(9.8 * frequency) * 0.6 + offset + bend;
    float e = exp(1.6 * (sin(x) - 1.0));
    slope += d * (1.6 * cos(x) * e * frequency * amplitude);
    crest += e * amplitude;
}

// How big the swells are on the sea (sea 1) or on a lake or river (sea 0): long on the sea, short on a lake. The
// height the waves are given is scaled by crestHeight.
float crestSize(float sea) {
    return mix(0.6, 1.35, sea);
}

float crestHeight(float sea) {
    return mix(0.5, 1.7, sea);
}

// Crests: seven swells before the wind, fanned either side of it, each shorter and lower than the last, their lengths
// in no simple ratio to each other so the sum never visibly repeats. They come in sets: a slow, wide pattern drifting
// downwind raises them in some stretches of water and lays them nearly flat in others, the longer and the shorter
// swells each by their own, and bends their crests a little along their length. xy is their slope, z how near the top
// of a crest the point is (0 in a trough, 1 where all of them meet at their tops in the tallest of a set).
vec3 crestWaves(vec2 p, float t) {
    vec2 w = windDirection();
    float heading = atan(w.y, w.x);
    // The sets, and the bend: changing slowly enough over the water that their own slope is left out.
    vec2 drift = w * t * 0.06;
    float longSet = mix(0.45, 1.0, smoothstep(0.2, 0.75, waveNoise(mat2(0.8, 0.6, -0.6, 0.8) * p * 0.045 - drift).x));
    float shortSet = mix(0.5, 1.0, smoothstep(0.2, 0.75, waveNoise(mat2(0.28, -0.96, 0.96, 0.28) * p * 0.08
        + vec2(5.2, 1.3) - drift).x));
    float bend = (waveNoise(p * 0.07 + vec2(11.7, 3.9)).x - 0.5) * 3.0;
    vec2 longSlope = vec2(0.0);
    float longCrest = 0.0;
    addSwell(p, t, heading, 0.5, 0.12, 0.0, bend, longSlope, longCrest);
    addSwell(p, t, heading + 0.5, 0.71, 0.085, 1.7, -bend * 0.7, longSlope, longCrest);
    addSwell(p, t, heading - 0.4, 0.97, 0.06, 3.4, bend * 0.5, longSlope, longCrest);
    vec2 shortSlope = vec2(0.0);
    float shortCrest = 0.0;
    addSwell(p, t, heading + 0.8, 1.37, 0.042, 5.1, -bend * 0.4, shortSlope, shortCrest);
    addSwell(p, t, heading - 0.75, 1.9, 0.03, 0.9, bend * 0.3, shortSlope, shortCrest);
    addSwell(p, t, heading + 0.3, 2.63, 0.021, 2.6, -bend * 0.25, shortSlope, shortCrest);
    addSwell(p, t, heading - 0.2, 3.55, 0.014, 4.4, bend * 0.2, shortSlope, shortCrest);
    vec2 slope = longSlope * longSet + shortSlope * shortSet;
    float crest = longCrest * longSet + shortCrest * shortSet;
    return vec3(slope * 1.4, crest / 0.372);
}

// How much the crests show (agWaterFoam.x: the Crests option, off for the glass style): on still water, fading far
// off as the other waves do.
float crestAmount(float distance, vec2 flow) {
#ifdef WAVING_WATER
    return agWaterFoam.x * (1.0 - min(length(flow), 1.0)) * (1.0 - smoothstep(96.0, 192.0, distance));
#else
    return 0.0;
#endif
}

// The crests at xz on the sea (sea 1) or a lake or river (sea 0): xy their slope for the Wave Height option's height,
// z as crestWaves. Wider swells grow taller as much as they widen, as the sea's do: Wave Width makes them longer,
// never flatter, so they still show at the widest.
vec3 crestsOn(vec2 xz, float t, float sea) {
    vec3 c = crestWaves(xz / (agWaterStyle.z * crestSize(sea)), t);
    return vec3(c.xy * crestHeight(sea) / crestSize(sea), c.z);
}

// The crests at xz (as crestsOn) for the water the camera is by (agWaterFoam.w, eased as it changes). Easing their
// size would stretch the whole pattern from the world's middle, so the crests streamed across the water while it
// changed, faster the further out: instead the lake's and the sea's are blended, both worked out only meanwhile.
vec3 crestField(vec2 xz) {
    float t = frameTimeCounter * agWaterMix.w;
    float sea = agWaterFoam.w;
    if (sea < 0.005) {
        return crestsOn(xz, t, 0.0);
    }
    if (sea > 0.995) {
        return crestsOn(xz, t, 1.0);
    }
    return mix(crestsOn(xz, t, 0.0), crestsOn(xz, t, 1.0), sea);
}

// How near the top of a crest the water at a point is, 0 to 1.
float waterCrest(vec2 xz) {
    return crestField(xz).z;
}

// How much room the water's depth (blocks, straight down to the ground) gives the waves: a pond a block deep holds
// only ripples, open water a few blocks deep the full waves.
float waveRoom(float depth) {
    return mix(0.3, 1.0, smoothstep(0.5, 5.0, depth));
}

// The crests' part of waterSlope (same arguments): on still water, calmed with distance as the rest are and raised a
// little in the rain. The reflections take it more fully than the finer waves: broad swells bend what the water
// mirrors, drawing the sun out into long streaks.
vec2 crestSlope(vec3 worldPos, float distance, vec2 flow, float room) {
#ifdef WAVING_WATER
    float crests = crestAmount(distance, flow);
    if (crests <= 0.0) {
        return vec2(0.0);
    }
    float height = agWaterMix.z * agWaterStyle.w * room;
    return crestField(worldPos.xz).xy * crests * height
        * (1.0 + 0.5 * rainStrength) / (1.0 + distance * 0.025) * (1.0 - 0.6 * smoothstep(32.0, 160.0, distance));
#else
    return vec2(0.0);
#endif
}

// flow is the way the water runs (world xz, length up to 1; zero for still water). Running water carries its waves
// along: two copies of them slide with it, each starting over while the other is fully shown, so neither jump is
// seen. room is waveRoom of the depth there.
vec2 waterSlope(vec3 worldPos, float distance, vec2 flow, float room) {
#ifdef WAVING_WATER
    float t = frameTimeCounter * agWaterMix.w;
    // Wider waves are the same waves stretched: their slope falls by as much as they widen, and rises with height.
    vec2 p = worldPos.xz / agWaterStyle.z;
    float height = agWaterMix.z * agWaterStyle.w / agWaterStyle.z * room;
    vec2 crests = crestSlope(worldPos, distance, flow, room);
    // Where the crests show, they draw the water's shape: the finer layers drop back to texture, not clutter.
    float detail = 1.0 - 0.6 * crestAmount(distance, flow);
    if (dot(flow, flow) < 0.0001) {
        return waveSlopeAt(p, t, distance, detail) * height + crests;
    }
    float phase = fract(t * 0.3);
    float other = fract(t * 0.3 + 0.5);
    vec2 a = waveSlopeAt(p - flow * phase * 3.0, t, distance, detail);
    vec2 b = waveSlopeAt(p - flow * other * 3.0 + vec2(7.3, 3.1), t, distance, detail);
    // Running water is choppier.
    return mix(a, b, abs(phase * 2.0 - 1.0)) * (1.0 + length(flow)) * height + crests;
#else
    return vec2(0.0);
#endif
}

// The way water runs on a block whose top slopes (water spreading from its source runs downhill): world xz.
vec2 waterFlow(vec3 faceNormal) {
    vec2 tilt = faceNormal.xz / max(faceNormal.y, 0.3);
    return tilt * min(length(tilt) * 8.0, 1.0) / max(length(tilt), 0.0001);
}

// The slope the rain's rings add to the water's top.
vec2 rippleSlope(vec3 worldPos, float distance) {
    // Further than this the rings are smaller than a pixel and would only flicker.
    float near = 1.0 - smoothstep(12.0, 32.0, distance);
    if (rainStrength <= 0.0 || near <= 0.0) {
        return vec2(0.0);
    }
    return rainRipples(worldPos.xz) * rainStrength * near;
}

// Where the waves focus sunlight: 1 on the lines where it gathers along their troughs, falling to 0 between. p is
// where the light came through the surface.
float causticRidges(vec2 p) {
    float t = frameTimeCounter * agWaterMix.w;
    // Wider waves focus wider nets of light.
    p /= sqrt(agWaterStyle.z);
    float a = waveNoise(mat2(0.8, 0.6, -0.6, 0.8) * p * 0.9 + vec2(0.21, 0.13) * t * 1.6).x;
    float b = waveNoise(mat2(0.28, -0.96, 0.96, 0.28) * p * 1.3 + vec2(-0.37, 0.29) * t * 1.6).x;
    // Ridges where the noise crosses its middle.
    return (1.0 - abs(a * 2.0 - 1.0)) * (1.0 - abs(b * 2.0 - 1.0));
}

// Sunlight focused by the waves onto what lies under the water: a bright network that drifts with them. 0 to about
// 1.5, around 0.5 on average.
float caustics(vec2 p) {
    return pow(causticRidges(p), 3.0) * 2.5;
}

// The same focusing seen in the water itself rather than on a floor: broader and gentler, from 0.55 to about 2 and
// 1 on average, so it makes the light in the water glimmer without making it brighter or darker overall.
float causticGlow(vec2 p) {
    return 0.55 + 1.5 * pow(causticRidges(p), 1.5);
}

// The height of the water's surface over the camera's water, judged from the light at the eye (water takes the sky
// light down a level a block), and never below sea level, so in the sea it does not move while the player swims
// about. A lake in the hills has its surface above sea level, where this finds it.
float waterSurfaceGuess() {
    return max(63.9, cameraPosition.y + (1.0 - float(eyeBrightnessSmooth.y) / 240.0) * 15.0);
}

// Where the light reaching a point in the water came through the surface (world xz): the point carried back up along
// the light (world space, pointing at the sun) to the surface at height surfaceY, so the pattern stays put on the
// world.
vec2 causticEntry(vec3 world, vec3 toLight, float surfaceY) {
    return world.xz + toLight.xz / max(toLight.y, 0.25) * (surfaceY - world.y);
}

// The same, through the surface at sea level: the fixed grid lib/eased.glsl keeps its floor heights on.
vec2 causticEntry(vec3 world, vec3 toLight) {
    return causticEntry(world, toLight, 64.0);
}

// The world-space normal of the water's top from its slope.
vec3 waterNormal(vec2 slope) {
    return normalize(vec3(-slope.x, 1.0, -slope.y));
}
#endif
