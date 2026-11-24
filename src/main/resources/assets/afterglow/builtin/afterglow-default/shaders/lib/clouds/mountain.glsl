#ifndef CLOUDS_MOUNTAIN_GLSL
#define CLOUDS_MOUNTAIN_GLSL
// Copied line for line into Afterglow's native cloudmarch pass (src/main/passes/cloudmarch/mountain.slang); a
// change here must be made there too: CloudMarchDeviceTest runs this GLSL against that copy.
// Mountain clouds: a low cloud of its own that hangs in streaks off the mountain slopes below the Cumulus bases,
// drifting with the wind. It comes everywhere but hot, dry places and the sea (agMountain, eased as the camera moves
// between biomes; the slopes decide where it forms), from the evening through the dawn (mountainMorning, in
// lib/clouds/cumulus.glsl), and only in clear weather. deferred1_a marches it where each ray crosses the heights it
// forms at, over the ground the clouds part round (the held ground map, lib/clouds/ground.glsl), so it is seen from
// below against the sky as well as from above, and thins away within about a hundred blocks of the camera, so it is
// a distant sight that is never walked into. It keeps to that map, about 256 blocks round the camera, and fades
// out toward its edge: beyond it the ground is not known (and reaching farther cost Medium more than its budget
// allows, the second give-way agreed for C4). Lit like the rest, through its own cloud only. Needs CLOUD_GROUND and
// march.glsl.
#ifdef CLOUD_GROUND
uniform sampler2D cloud_held_sampler;

// The held ground's top at a world column (not widened or softened, so the band sits on the slope itself), filtered
// between texels by hand; far below everything (unknown) where any of the four texels has seen nothing, so a filtered
// value between real ground and nothing never passes for ground.
float mountainGroundHeld(vec2 xz) {
    vec2 q = xz / CLOUD_GROUND_CELL - 0.5;
    ivec2 b = ivec2(floor(q));
    vec2 f = q - vec2(b);
    int m = int(CLOUD_GROUND_SIZE) - 1;
    float a = texelFetch(cloud_held_sampler, b & m, 0).r;
    float c = texelFetch(cloud_held_sampler, (b + ivec2(1, 0)) & m, 0).r;
    float d = texelFetch(cloud_held_sampler, (b + ivec2(0, 1)) & m, 0).r;
    float e = texelFetch(cloud_held_sampler, (b + ivec2(1, 1)) & m, 0).r;
    if (min(min(a, c), min(d, e)) < -100.0) {
        return -1e4;
    }
    return mix(mix(a, c, f.x), mix(d, e, f.x), f.y);
}

// The level the low cloud forms at today: across the middle slopes of most mountains, some days lower, some higher.
float mountainLevel() {
    return cloudAltitude() - 80.0 + 40.0 * (mountainDayHash(7.0) - 0.5);
}

// How steep the ground is round a world column whose own held ground is centre: its rise per block, from the held
// ground (not widened by Cloud Wrap, which would move the slopes out over the valley floors) two texels to each side,
// filtered, so it changes smoothly from column to column. A side not known counts as level with the column.
float mountainSteepness(vec2 xz, float centre) {
    float span = 2.0 * CLOUD_GROUND_CELL;
    float e = mountainGroundHeld(xz + vec2(span, 0.0));
    float w = mountainGroundHeld(xz - vec2(span, 0.0));
    float n = mountainGroundHeld(xz + vec2(0.0, span));
    float s = mountainGroundHeld(xz - vec2(0.0, span));
    e = e < -100.0 ? centre : e;
    w = w < -100.0 ? centre : w;
    n = n < -100.0 ? centre : n;
    s = s < -100.0 ? centre : s;
    return length(vec2(e - w, n - s)) / (2.0 * span);
}

// How much mountain cloud there is at a world point whose ground (or treetops) lie at height ground, on land this
// steep (rise per block). It hangs off the slopes, a few blocks clear of the ground and the trees out to about thirty
// from them, and only over slopes, never as a sheet over a valley floor or a plateau. It is thickest about the day's
// level (where the air saturates, as such cloud tends to form at one height along a range) and thinner up and down
// the slopes from it, between the lowlands and the Cumulus bases. The streaks are drawn out along the wind, four times
// as long as they are wide.
// The band's shape at a point, before its streaks: where it can be at all, and how thick there.
float mountainShape(vec3 worldPos, float ground, float steep) {
    float strength = agMountain * mountainMorning() * (1.0 - rainStrength);
    if (strength <= 0.0) {
        return 0.0;
    }
    float level = mountainLevel();
    float y = worldPos.y;
    // Thickest about the day's level, thinner up and down the slopes from it, and none in the lowlands or up among
    // the Cumulus bases.
    float layer = mix(0.35, 1.0, 1.0 - smoothstep(6.0, 30.0, abs(y - level)))
        * smoothstep(cloudAltitude() - 150.0, cloudAltitude() - 120.0, y) * (1.0 - smoothstep(cloudAltitude() - 30.0, cloudAltitude() - 10.0, y));
    float above = y - ground;
    float cling = smoothstep(5.0, 11.0, above) * (1.0 - smoothstep(20.0, 34.0, above)) * smoothstep(0.25, 0.7, steep);
    return layer * cling * strength;
}

// The streaks the band comes in at a point.
float mountainStreaks(vec3 worldPos) {
    float y = worldPos.y;
    float a = radians(agClouds.z);
    vec2 along = vec2(cos(a), sin(a));
    vec2 xz = worldPos.xz + cloudWind();
    vec3 c = vec3(dot(xz, along) * 0.25, (y + 0.3 * cumulusTime()) * 2.5, dot(xz, vec2(-along.y, along.x)))
        / (cumulusFeature() / 3.0);
    return smoothstep(0.46, 0.64, cumulusBaseAt(c));
}

float mountainDensity(vec3 worldPos, float ground, float steep) {
    float shape = mountainShape(worldPos, ground, steep);
    return shape > 0.0 ? shape * mountainStreaks(worldPos) : 0.0;
}

// One read of the band at distance t along the ray, over ground at height ground, ds blocks of it, laid behind what
// the reads before it found. possible is set when the band could be at the point, whether its streaks are there or not.
void mountainStep(vec3 viewDir, vec3 p, float t, float ground, float steep, float fade, float ds,
                  inout float T, inout vec3 color, inout float distSum, inout bool possible) {
    float shape = mountainShape(p, ground, steep) * fade;
    if (shape <= 0.0) {
        return;
    }
    possible = true;
    float density = shape * mountainStreaks(p);
    if (density > 0.0) {
        float stepT = exp(-0.15 * density * ds);
        // Lit through its own few blocks of cloud only: it lies low and thin under the Cumulus, and reading them
        // toward the sun at every step would cost more than it shows.
        vec3 S = cloudLightThrough(viewDir, p, density, 0.15 * density * 6.0);
        color += T * S * (1.0 - stepT);
        distSum += t * T * (1.0 - stepT);
        T *= stepT;
    }
}

// The mountain cloud along a ray (view direction viewDir, world direction dir) short of sceneDistance (1e9 for the
// sky): premultiplied colour with the haze laid over it, cover in alpha, and in distance how far away it lies, weighted
// by how much of it shows (1e6 when there is none). It is read where the ray crosses the heights the band forms at,
// over the ground map (toward land, over the last 80 blocks), so it shows against the sky as well as on the slopes it
// hangs off. marched says whether the band could have been along the ray at all (its shape there, streaks or not):
// only then does deferred1_a record a block that found none as clear rather than covered.
vec4 marchMountainClouds(vec3 viewDir, vec3 dir, float sceneDistance, out float distance, out bool marched) {
    distance = 1e6;
    marched = false;
    if (agMountain <= 0.0 || rainStrength >= 1.0 || mountainMorning() <= 0.0) {
        return vec4(0.0);
    }
    float jitter = cloudDither();
    float T = 1.0;
    vec3 color = vec3(0.0);
    float distSum = 0.0;
    float reach = CLOUD_GROUND_HALF - 4.0;
    // Where the ray leaves the ground map, and where it is within the layer.
    float mapEnd = reach / max(max(abs(dir.x), abs(dir.z)), 1e-4);
    float lo = cloudAltitude() - 150.0 - cameraPosition.y;
    float hi = cloudAltitude() - 10.0 - cameraPosition.y;
    float enter = 0.0;
    float leave = 1e9;
    if (abs(dir.y) > 1e-4) {
        float a = lo / dir.y;
        float b = hi / dir.y;
        enter = max(min(a, b), 0.0);
        leave = max(a, b);
    } else if (lo > 0.0 || hi < 0.0) {
        leave = -1.0;
    }
    leave = min(min(leave, sceneDistance), mapEnd);
    // Toward land the band hangs off the slopes the ray ends on: the last 80 blocks are enough, read finely.
    if (sceneDistance < 1e8) {
        enter = max(enter, sceneDistance - 80.0);
    }
    if (leave > enter) {
        float ds = (leave - enter) / 10.0;
        for (int i = 0; i < 10; i++) {
            float t = enter + (float(i) + jitter) * ds;
            vec3 p = cameraPosition + dir * t;
            vec2 rel = p.xz - cameraPosition.xz;
            // The band thins out toward the map's edge.
            float inMap = 1.0 - smoothstep(reach - 24.0, reach, max(abs(rel.x), abs(rel.y)));
            float held = mountainGroundHeld(p.xz);
            // A distant sight: it thins away as it comes near, so it is never walked into.
            float far = smoothstep(48.0, 112.0, t);
            if (held > -100.0 && far > 0.0) {
                mountainStep(viewDir, p, t, held, mountainSteepness(p.xz, held), inMap * far, ds, T, color, distSum,
                    marched);
            }
        }
    }
    float alpha = 1.0 - T;
    if (alpha <= 0.0) {
        return vec4(0.0);
    }
    distance = distSum / max(alpha, 1e-4);
    vec3 seen = cloudHaze(color * agCloudTint, alpha, viewDir, distance);
#ifdef CLOUD_NEAR_CLEAR
    seen = mix(color * agCloudTint, seen, smoothstep(150.0, 600.0, distance));
#endif
    return vec4(seen, alpha);
}
#endif
#endif
