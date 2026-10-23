#ifndef CLOUDS_MOUNTAIN_GLSL
#define CLOUDS_MOUNTAIN_GLSL
// Mountain clouds: a low cloud of its own that lies in streaks along the slopes a little below the Cumulus bases,
// drifting with the wind. It comes in mountain, hill and cold-forest biomes (agMountain, eased as the camera moves
// between biomes), from the evening through the dawn (mountainMorning, lib/clouds/cumulus.glsl), and only in clear
// weather. It is marched by deferred1_a over the last stretch of each ray that ends on land. Near the camera it
// lies over the ground the clouds part round (the held ground map, lib/clouds/ground.glsl); from High up it also
// reaches mountains beyond the map, laid over the height of the land the ray ends on. Medium keeps to the map, fading
// out toward its edge: the far reach cost it more than its budget allows (the second give-way agreed for C4). Lit
// like the rest, through its own cloud only. Needs CLOUD_GROUND and march.glsl.
#if CLOUD_QUALITY >= 3
#define MOUNTAIN_CLOUDS_FAR
#endif
#ifdef CLOUD_GROUND
uniform sampler2D cloud_held_sampler;

// The held ground's top at a world column (not widened or softened, so the band sits on the slope itself), filtered
// between texels by hand; far below everything where nothing was seen.
float mountainGroundHeld(vec2 xz) {
    vec2 q = xz / CLOUD_GROUND_CELL - 0.5;
    ivec2 b = ivec2(floor(q));
    vec2 f = q - vec2(b);
    int m = int(CLOUD_GROUND_SIZE) - 1;
    float a = texelFetch(cloud_held_sampler, b & m, 0).r;
    float c = texelFetch(cloud_held_sampler, (b + ivec2(1, 0)) & m, 0).r;
    float d = texelFetch(cloud_held_sampler, (b + ivec2(0, 1)) & m, 0).r;
    float e = texelFetch(cloud_held_sampler, (b + ivec2(1, 1)) & m, 0).r;
    return mix(mix(a, c, f.x), mix(d, e, f.x), f.y);
}

// How much mountain cloud there is at a world point whose ground (or treetops) lie at height ground. It forms where the
// air saturates, about one level for the whole range (a little below the Cumulus bases, set anew each day), so it lies
// in streaks along the slopes where they cross that level rather than over every slope alike; a few blocks clear of
// the ground and the trees, and only where the land is near below it, so there is never a sheet over a valley. The
// streaks are drawn out along the wind, four times as long as they are wide.
float mountainDensity(vec3 worldPos, float ground) {
    float strength = agMountain * mountainMorning() * (1.0 - rainStrength);
    if (strength <= 0.0) {
        return 0.0;
    }
    float level = cloudAltitude() - 55.0 + 24.0 * (mountainDayHash(7.0) - 0.5);
    float y = worldPos.y;
    float layer = smoothstep(level - 14.0, level - 4.0, y) * (1.0 - smoothstep(level + 2.0, level + 12.0, y));
    float above = y - ground;
    float cling = smoothstep(5.0, 11.0, above) * (1.0 - smoothstep(28.0, 56.0, above));
    if (layer * cling <= 0.0) {
        return 0.0;
    }
    float a = radians(agClouds.z);
    vec2 along = vec2(cos(a), sin(a));
    vec2 xz = worldPos.xz + cloudWind();
    vec3 c = vec3(dot(xz, along) * 0.25, (y + 0.3 * cumulusTime()) * 2.5, dot(xz, vec2(-along.y, along.x)))
        / (cumulusFeature() / 3.0);
    float streaks = smoothstep(0.46, 0.64, cumulusBaseAt(c));
    return layer * cling * streaks * strength;
}

// The mountain cloud along a ray (view direction viewDir, world direction dir) that ends on land at sceneDistance,
// over the last 96 blocks before it: premultiplied colour with the haze laid over it, cover in alpha, and in distance
// how far away it lies, weighted by how much of it shows (1e6 when there is none).
vec4 marchMountainClouds(vec3 viewDir, vec3 dir, float sceneDistance, out float distance) {
    distance = 1e6;
    if (agMountain <= 0.0 || rainStrength >= 1.0 || sceneDistance >= CUMULUS_FAR || mountainMorning() <= 0.0) {
        return vec4(0.0);
    }
    float start = max(0.0, sceneDistance - 96.0);
    // Nowhere along the stretch is high enough for the band.
    float lowest = cloudAltitude() - 90.0;
    if (max(cameraPosition.y + dir.y * start, cameraPosition.y + dir.y * sceneDistance) < lowest) {
        return vec4(0.0);
    }
    float reach = CLOUD_GROUND_HALF - 4.0;
    vec3 hit = cameraPosition + dir * sceneDistance;
#ifndef MOUNTAIN_CLOUDS_FAR
    // Land beyond the ground map: nothing to lay the band on.
    if (max(abs(hit.x - cameraPosition.x), abs(hit.z - cameraPosition.z)) > reach) {
        return vec4(0.0);
    }
#endif
    float ds = (sceneDistance - start) / 8.0;
    float jitter = cloudDither();
    float T = 1.0;
    vec3 color = vec3(0.0);
    float distSum = 0.0;
    for (int i = 0; i < 8; i++) {
        float t = start + (float(i) + jitter) * ds;
        vec3 p = cameraPosition + dir * t;
        // The ground under the point, from the held map near the camera.
        vec2 rel = p.xz - cameraPosition.xz;
        float inMap = 1.0 - smoothstep(reach - 24.0, reach, max(abs(rel.x), abs(rel.y)));
        float held = inMap > 0.0 ? mountainGroundHeld(p.xz) : -1e4;
#ifdef MOUNTAIN_CLOUDS_FAR
        // Beyond it, the height of the land the ray ends on, blended in across the map's edge.
        float density = mountainDensity(p, held > -100.0 ? mix(hit.y, held, inMap) : hit.y);
#else
        // The band thins out toward the map's edge.
        if (inMap <= 0.0 || held < -100.0) {
            continue;
        }
        float density = mountainDensity(p, held) * inMap;
#endif
        if (density > 0.0) {
            float stepT = exp(-0.15 * density * ds);
            // Lit through its own few blocks of cloud only: it lies low and thin under the Cumulus, and reading
            // them toward the sun at every step would cost more than it shows.
            vec3 S = cloudLightThrough(viewDir, p, density, 0.15 * density * 6.0);
            color += T * S * (1.0 - stepT);
            distSum += t * T * (1.0 - stepT);
            T *= stepT;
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
