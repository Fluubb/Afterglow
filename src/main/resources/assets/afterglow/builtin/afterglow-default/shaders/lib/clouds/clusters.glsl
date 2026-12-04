#ifndef CLOUDS_CLUSTERS_GLSL
#define CLOUDS_CLUSTERS_GLSL
#include "/lib/clouds/common.glsl"
#include "/lib/weather.glsl"
// Cumulus clusters: the clouds as things in the world with a life. The sky is cut into cells that drift with the
// wind, each holding at most one cluster: a group of puffs or of towers that builds, holds, then sinks and fades,
// after which the cell waits a while and may grow another. Where and when a cluster is born is decided once, at its
// birth, by rules that know how far from the player the cell is then, the time of day, the biome and the options;
// after that its life plays out on its own, so travelling toward a cloud, round it or away from it changes nothing
// about it.
//
// The cells round the camera (CLUSTER_SIZE each way) are kept in pack images that are never cleared; shadowcomp3
// updates them once a frame (CLOUD_CLUSTERS: only where the pack's images and the shadow pass exist).
//   cloud_cluster_img       r the cloud time the cluster was born (for an empty cell: when it next tries a birth),
//                           g its life in seconds (0: the cell is empty), b the cloud time the cell was last
//                           updated, a a stamp saying which cell the texel holds.
//   cloud_cluster_kind_img  r how much it grows towers (0 puffs, 1 towers), g how cloudy it is at its fullest (0..1),
//                           b its size (1: today's; larger for giants, carried here and not drawn yet), a how far
//                           its top reaches at its fullest (below 1: flatter).
// Both wrap: a cell lives at the texel its number gives modulo CLUSTER_SIZE, so it stays in the same texel while the
// camera moves (as lib/eased.glsl's columns do).
//   cloud_cluster_own_img   what each cell is at this moment: r towers, g how cloudy (0..1), b size times towers,
//                           a the top's scale. Laid out in the window's own order (texel = cell - clusterBase());
//                           rewritten every frame.
//   cloud_cluster_now_img   the same with the share of themselves the giants round each cell lend it (clusterLent,
//                           shadowcomp4), for drawing: one filtered read blends neighbouring cells.

const float CLUSTER_SIZE = 64.0;

// The largest size a cluster is born with: its towers that many times as tall as today's (giants).
const float CLUSTER_GIANT = 30.0;

// How wide a cell is, in blocks: a few tower-widths, scaled by Cumulus Size (agCumulus.x).
float clusterCell() {
    return 1280.0 * agCumulus.x;
}

// Where a world point (xz) lies among the cells, in cells: they drift with the wind.
vec2 clusterCellAt(vec2 xz) {
    return (xz + cloudWind()) / clusterCell();
}

// The first cell (lowest x and z) of the window kept round the camera.
vec2 clusterBase() {
    return floor(clusterCellAt(cameraPosition.xz)) - CLUSTER_SIZE * 0.5;
}

// The texel a cell lives in, in the images that wrap.
ivec2 clusterTexel(vec2 cell) {
    return ivec2(mod(cell, CLUSTER_SIZE));
}

// Which cell a texel holds, as a whole number of 1 or more (exact in a float): the cell's tile of CLUSTER_SIZE cells,
// modulo 32 each way, and Cumulus Size, which sets how wide the cells are. 0, which a new image holds, is no cell.
float clusterStamp(vec2 cell) {
    vec2 tile = mod(floor(cell / CLUSTER_SIZE), 32.0);
    return 1.0 + tile.x + 32.0 * tile.y + 1024.0 * floor(agCumulus.x * 4.0 + 0.5);
}

// A hash of a cell and a number, 0..1: different for every cell and salt.
float clusterHash(vec2 cell, float salt) {
    vec3 p = fract(vec3(mod(cell, 1024.0), mod(salt, 4096.0)) * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

// The middle of a cell in the world now (xz).
vec2 clusterCentre(vec2 cell) {
    return (cell + 0.5) * clusterCell() - cloudWind();
}

// A cluster's growth at an age (seconds) of a life: it builds over the first quarter, holds, and decays over the
// last three tenths. x: how much of its cloud is there (0..1); y: its top's scale, rising as it builds and sinking
// as it decays.
vec2 clusterEnvelope(float age, float life) {
    float up = smoothstep(0.0, 0.25 * life, age);
    float down = 1.0 - smoothstep(0.7 * life, life, age);
    return vec2(up * down, mix(0.5, 1.0, up) * mix(0.6, 1.0, down));
}

// How the clouds move across the world, in blocks a second: toward the Wind Direction option, against the way
// cloudWind() grows.
vec2 clusterVelocity() {
    float a = radians(agClouds.z);
    return vec2(cos(a), sin(a)) * 2.1 * agClouds.y;
}

// The near band round the player: out to the render distance (never less than 512 blocks), easing into the far band
// over the next 400 blocks.
float clusterNearRadius() {
    // Near Distance (agCloudMix2.x); at 0, the render distance, never less than 512 blocks.
    return agCloudMix2.x > 0.0 ? agCloudMix2.x : max(far, 512.0);
}

// How much a place dist blocks from the player is in the near band: 1 inside it, 0 past its ease.
float clusterNearShare(float dist) {
    return 1.0 - smoothstep(clusterNearRadius(), clusterNearRadius() + 400.0, dist);
}

// The day's arc at a time of day (ticks): how many clouds form near and far (1: as many as the options ask), how
// flat the near ones are (their top's scale), how big the far ones grow, and the share of near clusters that may be
// towers. Morning: more near, flatter, few towers. Noon: an even mix. Afternoon: few near, massive far. Evening:
// fewer near still, the far ones largest. Night: a calm, even sky. Each part eases into the next over a thousand
// ticks; Cloud Day Cycle (agCloudMix.z) scales the whole arc, from none (the noon mix all day) to full.
void clusterDayArc(float ticks, out float nearAmount, out float farAmount, out float flatness, out float farSize,
                   out float nearTowers) {
    // near, far, flat, far size; and the near tower share: dawn, morning, noon, afternoon, evening, night. Dawn has no
    // thermals yet (the air has not warmed: almost no near cloud); the morning's puffs start two game hours after sunrise.
    const vec4 PART[6] = vec4[6](vec4(0.1, 0.5, 0.5, 3.0), vec4(1.3, 0.6, 0.6, 4.0), vec4(1.0, 1.0, 1.0, 6.0),
                                 vec4(0.35, 1.6, 1.0, 8.0), vec4(0.25, 1.8, 1.0, 9.0), vec4(0.5, 0.6, 1.0, 4.0));
    const float TOWERS[6] = float[6](0.0, 0.3, 1.0, 1.0, 1.0, 0.5);
    // When each part begins, on a clock that runs from -1500 (22500 the day before) so the morning is not cut by
    // the day's turn.
    const float BEGINS[6] = float[6](-1000.0, 2000.0, 4500.0, 7000.0, 10500.0, 13500.0);
    float t = mod(ticks + 1500.0, 24000.0) - 1500.0;
    vec4 v = PART[5];
    float towers = TOWERS[5];
    for (int i = 0; i < 6; i++) {
        float w = smoothstep(BEGINS[i] - 500.0, BEGINS[i] + 500.0, t);
        v = mix(v, PART[i], w);
        towers = mix(towers, TOWERS[i], w);
    }
    // In the morning the biome has its say: damp and cold places wake under more low cloud, hot dry ones under less.
    float morning = smoothstep(-1500.0, -500.0, t) * (1.0 - smoothstep(4000.0, 5000.0, t));
    v.x *= max(mix(1.0, 1.0 + 0.5 * agHumid + 0.3 * agCold - 0.6 * agHot, morning), 0.0);
    v = mix(vec4(1.0, 1.0, 1.0, 6.0), v, agCloudMix.z);
    nearAmount = v.x;
    farAmount = v.y;
    flatness = v.z;
    farSize = v.w;
    nearTowers = mix(1.0, towers, agCloudMix.z);
}

// How far the evening has flattened the near clouds (0 by day, 1 from 13000 through the night, gone again by 23500, so
// it is continuous across the day's turn): they spread and lose height as the air cools.
float clusterEveningCollapse(float ticks) {
    return smoothstep(11000.0, 13000.0, ticks) * (1.0 - smoothstep(22000.0, 23500.0, ticks));
}

// How many seconds until a point at rel from the player (xz, blocks), moving at velocity (blocks a second), comes
// within radius of where the player stands now: 0 if it is already there, 1e9 if it never does.
float clusterTimeToNear(vec2 rel, vec2 velocity, float radius) {
    float c = dot(rel, rel) - radius * radius;
    if (c <= 0.0) {
        return 0.0;
    }
    float a = dot(velocity, velocity);
    float b = dot(rel, velocity);
    if (a < 1e-6 || b >= 0.0) {
        return 1e9;
    }
    float disc = b * b - a * c;
    return disc < 0.0 ? 1e9 : (-b - sqrt(disc)) / a;
}

// Whether a cluster born at rel from the player (xz, blocks) at a time of day (ticks), living lifeSeconds, would
// stand in front of the low sun: its life reaches into a sunset or a sunrise, and its bearing from the player is
// within the window Clear Sun (agCloudMix.w) keeps open round the sun's (west at sunset, east at sunrise). Decided
// ahead of time, at the birth, so the sun's quarter empties by slow deaths, not by clouds vanishing at sunset.
bool clusterInLowSun(vec2 rel, float ticks, float lifeSeconds) {
    if (agCloudMix.w <= 0.0) {
        return false;
    }
    // Only clouds far enough off to stand low in the sky can hide a low sun: nearer ones are seen above it.
    float dist = max(length(rel), 1.0);
    if (dist < 1500.0) {
        return false;
    }
    // Its last sixth, when it has all but faded, does not count.
    float end = ticks + 0.85 * lifeSeconds * 20.0;
    // Sunset: 11000 to 13200. Sunrise: 22800 to 1000 the next day. Each also a day on, for lives that cross midnight.
    bool evening = (ticks <= 13200.0 && end >= 11000.0) || (ticks <= 37200.0 && end >= 35000.0);
    bool morning = (ticks <= 1000.0 && end >= -1200.0) || (ticks <= 25000.0 && end >= 22800.0);
    float window = radians(20.0) * agCloudMix.w + atan(0.5 * clusterCell(), dist);
    float toWest = acos(clamp(-rel.x / dist, -1.0, 1.0));
    float toEast = acos(clamp(rel.x / dist, -1.0, 1.0));
    return (evening && toWest < window) || (morning && toEast < window);
}

// Whether a cell grows a cluster at a try (now, in cloud seconds; salt tells one try from another), and which: life
// 0 for none, else how long it lives in seconds; kind as cloud_cluster_kind_img holds it. This is the only place the
// player's position enters: where the cell is from the player at this moment decides what is born there, and nothing
// about the cluster afterwards.
void clusterBirth(vec2 cell, float now, float salt, out float life, out vec4 kind) {
    life = 0.0;
    kind = vec4(0.0, 0.0, 1.0, 1.0);
    vec2 rel = clusterCentre(cell) - cameraPosition.xz;
    float nearShare = clusterNearShare(length(rel));
    float nearAmount;
    float farAmount;
    float flatness;
    float farSize;
    float nearTowers;
    clusterDayArc(float(worldTime), nearAmount, farAmount, flatness, farSize, nearTowers);
    // Near Clouds (agCloudMix.x) and Far Clouds (.y) set how many tries succeed in each band, round what the day
    // gives; Cloud Coverage (agAirMix.y) over both.
    float amount = mix(farAmount * agCloudMix.y, nearAmount * agCloudMix.x, nearShare);
    // While the weather changes, the new day's amount of cloud reaches the upwind horizon first (lib/weather.glsl).
    amount *= weatherFrontCover(rel);
    if (clusterHash(cell, salt) >= clamp(0.8 * amount * agAirMix.y, 0.0, 1.0)) {
        return;
    }
    // Tower Amount (agCumulus.y): the share of clusters that grow towers, a third of the near ones and half the far
    // ones; more of the far ones with Far Clouds.
    bool towers = clusterHash(cell, salt + 1.7) < agCumulus.y * mix(0.5 * agCloudMix.y, 0.33 * nearTowers, nearShare);
    // Towers live eight to fifteen minutes, puffs four to eight.
    float h = clusterHash(cell, salt + 3.1);
    float lives = towers ? mix(480.0, 900.0, h) : mix(240.0, 480.0, h);
    float far_ = length(rel);
    // How big its towers grow. Near ones half as tall again as a plain tower. Beyond the near band they grow with
    // room: none of the massive ones within 500 blocks of the band, the hour's full size 2,500 beyond it, and on
    // growing with the distance past that, to over three times as big again by 11,000 blocks: faster than the
    // distance and the curve of the sky take their height away, so the furthest banks stand tallest over the horizon. Giant Size (agCloudMix2.y) scales how far past a plain tower all of that goes.
    float room = smoothstep(clusterNearRadius() + 500.0, clusterNearRadius() + 2500.0, far_);
    float giant = farSize * (1.0 + 2.2 * smoothstep(3000.0, 11000.0, far_));
    float size = towers ? clamp(1.0 + (mix(1.5, giant, room) - 1.0) * agCloudMix2.y, 1.0, CLUSTER_GIANT) : 1.0;
    // The massive ones change slowly, as big things do: they live up to twice as long.
    lives *= 1.0 + smoothstep(2.0, 8.0, size);
    // With few near clouds asked for, a far cluster the wind would carry toward the player ends before it comes
    // near: its life is cut short here, once, so it fades in its own time wherever the player goes afterwards.
    float keepOut = clusterNearRadius() * (1.0 - min(agCloudMix.x, 1.0));
    if (keepOut > 0.0 && nearShare < 0.5) {
        lives = min(lives, clusterTimeToNear(rel, clusterVelocity(), keepOut));
        if (lives < 120.0) {
            return;
        }
    }
    if (clusterInLowSun(rel, float(worldTime), lives)) {
        return;
    }
    life = lives;
    // Near clouds are flatter in the morning.
    kind = vec4(towers ? 1.0 : 0.0, mix(0.7, 1.0, clusterHash(cell, salt + 5.3)), size, mix(1.0, flatness, nearShare));
}

#ifdef CLUSTER_WRITER
uniform image2D cloud_cluster_img;
uniform image2D cloud_cluster_kind_img;
uniform image2D cloud_cluster_own_img;
uniform image2D cloud_cluster_now_img;

// Giant Form, stage 3 (wider giants): a giant lends each of its eight neighbours a share of itself in
// cloud_cluster_now_img, CLUSTER_GIANT_LEND of its towers and CLUSTER_GIANT_LEND_COVER of its cover to the four beside
// it, the squares of those to the four at its corners. Blended bilinearly, as the clouds read the map, a lone giant's
// towers then reach about a cell from its middle along the cells' rows and 0.9 of one on the diagonals, where they
// reached 0.7 and 0.45: about 1.4 times as wide and nearly round (the corners' 0.09 falls under the towers' 0.1). A
// real storm cell's stem is about as wide as the cloud is deep (Stull, Practical Meteorology ch. 14); half as wide again
// as here would need shares that blend into flat facets with straight folds (0.5: seen in rendersViews), and two giants
// two cells apart into one wall.
const float CLUSTER_GIANT_LEND = 0.3;
const float CLUSTER_GIANT_LEND_COVER = 0.3;

// What the cell at window holds once its neighbours' giants have lent it their share (own: what the keeper left there,
// in cloud_cluster_own_img's layout). A cell that is not a giant itself becomes the giant's edge, as a growing storm
// takes in the towers beside it: the share's towers (its own fade out with Giant Form), the more of its own cover and
// the share's, the giant's size and top. A giant beside a giant stays as it is, with the cover of both. The share's
// towers are what tells the reads a giant is near (clusterRead's gate), so every cell round a giant carries them: a
// tower beside a giant that kept its own let the giant's round edge (clusterGiantDiscs) be cut off straight beyond
// it. Exactly own at Giant Form 0.
vec4 clusterLent(ivec2 window, vec4 own) {
    if (agGiantForm <= 0.0) {
        return own;
    }
    vec4 lent = vec4(0.0);
    float lentSize = 1.0;
    float lentTop = 1.0;
    for (int k = 0; k < 9; k++) {
        ivec2 o = ivec2(k % 3 - 1, k / 3 - 1);
        ivec2 at = window + o;
        if (k == 4 || at.x < 0 || at.y < 0 || at.x >= int(CLUSTER_SIZE) || at.y >= int(CLUSTER_SIZE)) {
            continue;
        }
        vec4 n = imageLoad(cloud_cluster_own_img, at);
        float size = n.r > 0.01 ? n.b / n.r : 1.0;
        float share = agGiantForm * smoothstep(1.5, 3.0, size)
            * (o.x == 0 || o.y == 0 ? CLUSTER_GIANT_LEND : CLUSTER_GIANT_LEND * CLUSTER_GIANT_LEND);
        if (share * n.b > lent.b) {
            lent = share * n;
            lent.g = n.g * agGiantForm * smoothstep(1.5, 3.0, size)
                * (o.x == 0 || o.y == 0 ? CLUSTER_GIANT_LEND_COVER : CLUSTER_GIANT_LEND_COVER * CLUSTER_GIANT_LEND_COVER);
            lentSize = size;
            lentTop = n.a;
        }
    }
    float ownSize = own.r > 0.01 ? own.b / own.r : 1.0;
    if (lent.r <= 0.0 || ownSize >= 1.5) {
        return vec4(own.r, max(own.g, lent.g), own.ba);
    }
    float r = max(lent.r, own.r * (1.0 - agGiantForm));
    return vec4(r, max(own.g, lent.g), r * mix(ownSize, lentSize, agGiantForm), mix(own.a, lentTop, agGiantForm));
}
#endif

#if defined CLOUD_CLUSTERS && !defined CLUSTER_WRITER
uniform sampler2D cloud_cluster_now_sampler;
#endif

#if defined CLOUD_CLUSTERS && !defined CLUSTER_WRITER
#ifndef CUMULUS_PRECISE
#define CUMULUS_PRECISE
#endif

// Giant Form: a giant's size is read as a disc round its cell's middle, CLUSTER_GIANT_RADIUS cells (soft over
// CLUSTER_GIANT_EDGE either side), and outside that as the other cells round it give it. Blended bilinearly, a giant's
// size (and so its top, which is in proportion) sloped in a straight line from its middle down to a neighbouring
// tower's 1.5 over a whole cell, which drew a giant among towers as a tent (report C3). Its towers and cover are still
// blended, so the body's shapes carve its edge, as they do a lone giant's.
const float CLUSTER_GIANT_RADIUS = 0.7;
const float CLUSTER_GIANT_EDGE = 0.25;

// Giant Form, stage 3: a giant's towers and cover are read round, from its own cell's middle, full out to
// CLUSTER_GIANT_WIDE_FROM cells and gone by CLUSTER_GIANT_WIDE_TO, in place of the cells blended bilinearly (a giant's
// own cell and those it lends a share to, clusterLent). Blended, the lent shares drew the giant's edge on the outer
// cell's shallow slope, which the noise tore three times as deep, and as flat facets with straight folds. The lent
// shares stay what tells the reads a giant is near (clusterRead's gate), out to two cells.
const float CLUSTER_GIANT_WIDE_FROM = 0.2;
const float CLUSTER_GIANT_WIDE_TO = 1.45;

// clusterAt's texel of the cell at texel (empty outside the window), as the filtered read sees it.
vec4 clusterTexel(ivec2 texel) {
    if (texel.x < 0 || texel.y < 0 || texel.x >= int(CLUSTER_SIZE) || texel.y >= int(CLUSTER_SIZE)) {
        return vec4(0.0, 0.0, 0.0, 1.0);
    }
    return texelFetch(cloud_cluster_now_sampler, texel, 0);
}

// The size at uv (in clusterAt's texture space) with the giants among the four cells round it read as discs, mixed in
// by Giant Form; filtered is the filtered read there, whose towers and cover (r, g) it gives the giants' round reach
// (CLUSTER_GIANT_WIDE_FROM), mixed in by Giant Form.
float clusterGiantDiscs(vec2 uv, inout vec4 filtered) {
    // Precise, as the warp's coordinate: no driver may regroup them (CUMULUS_PRECISE, cumulus.glsl).
    CUMULUS_PRECISE vec2 t = uv * CLUSTER_SIZE - 0.5;
    vec2 corner = floor(t);
    CUMULUS_PRECISE vec2 f = t - corner;
    CUMULUS_PRECISE vec4 rest = vec4(0.0);
    CUMULUS_PRECISE float restWeight = 0.0;
    vec4 giant = vec4(0.0);
    float disc = 0.0;
    for (int k = 0; k < 4; k++) {
        vec2 o = vec2(float(k & 1), float(k >> 1));
        vec4 cell = clusterTexel(ivec2(corner + o));
        CUMULUS_PRECISE float size = cell.r > 0.01 ? cell.b / cell.r : 1.0;
        float share = smoothstep(1.5, 3.0, size);
        CUMULUS_PRECISE float w = mix(1.0 - f.x, f.x, o.x) * mix(1.0 - f.y, f.y, o.y) * (1.0 - share);
        rest += w * cell;
        restWeight += w;
        CUMULUS_PRECISE float d = share * (1.0 - smoothstep(CLUSTER_GIANT_RADIUS - CLUSTER_GIANT_EDGE,
                                            CLUSTER_GIANT_RADIUS + CLUSTER_GIANT_EDGE, length(t - corner - o)));
        if (d > disc) {
            disc = d;
            giant = cell;
        }
    }
    // The size outside the discs: the other cells' (stored weighted by their towers); where they have none (empty sky,
    // or giants all round), the blended read's, as without the discs.
    CUMULUS_PRECISE float outside = rest.r > 0.01 * restWeight && restWeight > 1e-4 ? rest.b / rest.r : filtered.b / filtered.r;
    CUMULUS_PRECISE float inside = giant.r > 0.01 ? giant.b / giant.r : 1.0;
    CUMULUS_PRECISE float size = mix(outside, inside, disc * agGiantForm);
    // The giants' own cells (whole towers: a lent share is at most CLUSTER_GIANT_LEND) among the nine round the
    // nearest cell, which hold every giant whose reach comes here: each giant's towers and cover, round its middle.
    vec2 nearest = floor(t + 0.5);
    vec2 wide = vec2(0.0);
    for (int k = 0; k < 9; k++) {
        vec2 o = vec2(float(k % 3 - 1), float(k / 3 - 1));
        vec4 cell = clusterTexel(ivec2(nearest + o));
        CUMULUS_PRECISE float cellSize = cell.r > 0.01 ? cell.b / cell.r : 1.0;
        CUMULUS_PRECISE float reach = step(0.5, cell.r) * smoothstep(1.5, 3.0, cellSize)
            * (1.0 - smoothstep(CLUSTER_GIANT_WIDE_FROM, CLUSTER_GIANT_WIDE_TO, length(t - nearest - o)));
        wide = max(wide, reach * cell.rg);
    }
    // Outside the giants, the other cells blended as before (the giants' cells, own and lent, left out).
    filtered.rg = mix(filtered.rg, max(rest.rg, wide), agGiantForm);
    return size;
}
#endif

// The cluster at a world point (xz), for drawing: x how much it grows towers (0..1), y what it adds to the cover
// (below 0: clear sky), z its size, w its top's scale. field is cumulusField there. One filtered read blends the
// cells round the point, moved by up to a third of a cell by the slow noise so the clusters do not sit on a grid.
// In rain the slow noise's own towers and cover take over, so the sky fills as it always has; they are also what
// is drawn where there are no clusters.
// discs: Giant Form's discs (clusterGiantDiscs) or, false, the cells blended as they are (clusterAtBlended).
vec4 clusterRead(vec2 xz, vec3 field, bool discs) {
#if defined CLOUD_CLUSTERS && !defined CLUSTER_WRITER
    vec2 uv = (clusterCellAt(xz) - clusterBase() + (field.yz - vec2(0.0, 0.5)) * 0.7) / CLUSTER_SIZE;
    vec4 now = vec4(0.0, 0.0, 0.0, 1.0);
    if (uv.x > 0.0 && uv.x < 1.0 && uv.y > 0.0 && uv.y < 1.0) {
        now = texture2D(cloud_cluster_now_sampler, uv);
    }
    // The size of the towers round here (stored weighted by them), the same right across a cluster; and the towers
    // themselves as a plateau with steep sides, not a slope from the cluster's middle: a tower stands as a mass with
    // its own rounded heads, where a slope would draw it as a peak. Near a giant (sizes above an ordinary tower's
    // 1.5), with Giant Form on, the giants' discs give the size.
    if (discs && agGiantForm > 0.0 && now.r > 0.01 && now.b > 1.55 * now.r) {
        float size = clusterGiantDiscs(uv, now);
        now.b = size;
    } else {
        now.b = now.r > 0.01 ? now.b / now.r : 1.0;
    }
    now.r = smoothstep(0.1, 0.55, now.r);
    // A cluster is a patch of cloudy sky with clear air round it: its cover comes in quickly as it grows (and at
    // its edge, where the read blends toward an empty cell), then deepens a little toward its fullest.
    float cover = -0.3 + smoothstep(0.1, 0.45, now.g) * (0.27 + 0.13 * now.g);
    return mix(vec4(now.r, cover, now.b, now.a), vec4(field.x, 0.3 * field.y, now.b, 1.0), rainStrength);
#else
    return vec4(field.x, 0.3 * field.y, 1.0, 1.0);
#endif
}

// clusterRead with Giant Form's discs: what everything that draws a giant's body reads.
vec4 clusterAt(vec2 xz, vec3 field) {
    return clusterRead(xz, field, true);
}

// As clusterAt, without Giant Form's discs: for the anvils, which spread from a giant with soft edges.
vec4 clusterAtBlended(vec2 xz, vec3 field) {
    return clusterRead(xz, field, false);
}
#endif
