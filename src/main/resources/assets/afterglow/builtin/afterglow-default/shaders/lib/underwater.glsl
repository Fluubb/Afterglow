#ifndef UNDERWATER_GLSL
#define UNDERWATER_GLSL
// The view from inside water, drawn in a deliberately stylised way: clean-edged shafts of sunlight that hang still
// in the water and break where something shades them, motes drifting in the light, the world above squeezed into
// the surface's window, and haze that is only as bright as the light in it, so from a dark place lit places far
// off stand out. Everything is worked out from the world position and the shadow map, with no per-frame noise, so
// it holds still on the screen. Needs lib/lighting.glsl and lib/water.glsl included and depthtex1 declared first.

const float WATER_IOR = 1.333;

// The way sunlight travels once it is in the water (world space, pointing down): bent toward straight down.
vec3 lightInWater() {
    vec3 l = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    vec3 r = refract(-l, vec3(0.0, 1.0, 0.0), 1.0 / WATER_IOR);
    return dot(r, r) > 0.0 ? normalize(r) : vec3(0.0, -1.0, 0.0);
}

// Whether the sun reaches a point in the world (1) or something above shades it (0).
float sunAt(vec3 world) {
#ifdef SHADOWS
    return sunVisible((gbufferModelView * vec4(world - cameraPosition, 1.0)).xyz);
#else
    return 1.0;
#endif
}

// The shafts: a pattern laid on a fixed height and cast down along the light, so each shaft is a straight column
// that keeps its place in the world. Two layers of smooth noise, cut at a level with a narrow ramp: shafts with
// clean edges, as in a drawing, which sway slowly.
float shaftPattern(vec3 world, vec3 down) {
    vec2 entry = world.xz + down.xz / min(down.y, -0.25) * (64.0 - world.y);
    float t = frameTimeCounter;
    float n = waveNoise(entry * 0.45 + vec2(0.05, 0.03) * t).x * 0.6
        + waveNoise(mat2(0.8, 0.6, -0.6, 0.8) * entry * 1.1 - vec2(0.04, 0.06) * t).x * 0.4;
    return smoothstep(0.66, 0.69, n);
}

// The shafts' light gathered along the view from the eye over a distance (world direction dir): marched in even
// steps through the pattern and the shadow map, then cut into a few flat levels, as a cartoon shades.
float shaftsAlong(vec3 dir, float distance) {
    vec3 down = lightInWater();
    float reach = min(distance, 28.0);
    // As many steps as the Light Shafts option asks for above water: 8 at its middle setting, 14 at its top.
    const int STEPS = VOLUMETRIC_LIGHT > 6 ? 14 : 8;
    float sum = 0.0;
    for (int i = 0; i < STEPS; i++) {
        float s = (float(i) + 0.5) / float(STEPS) * reach;
        vec3 p = cameraPosition + dir * s;
        sum += shaftPattern(p, down) * sunAt(p) * exp(-s * 0.06);
    }
    float amount = clamp(sum / float(STEPS) * reach / 10.0, 0.0, 1.0);
    // Three soft-edged steps: thin, middle and full.
    float level = amount * 3.0;
    return (floor(level) + smoothstep(0.35, 0.65, fract(level))) / 3.0;
}

// How much of the water along the view is in sunlight, from a few points: haze in shade is dark, so what is lit
// beyond it shows clearly.
float litWater(vec3 dir, float distance) {
    float reach = min(distance, 32.0);
    float lit = 0.0;
    for (int i = 0; i < 4; i++) {
        lit += sunAt(cameraPosition + dir * (float(i) + 0.5) / 4.0 * reach);
    }
    return lit / 4.0;
}

float moteHash(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.x + p.y) * p.z);
}

// Motes drifting in the water: one at most in each cell of a grid fixed in the (slowly drifting) water, looked
// for at a few distances along the view. Each is a small soft dot, bright where a shaft lights it. Returns the
// light they add.
vec3 underwaterMotes(vec3 dir, float distance, vec3 sunColor, vec3 ambient) {
    vec3 drift = vec3(0.12, 0.05, 0.08) * frameTimeCounter;
    vec3 down = lightInWater();
    vec3 sum = vec3(0.0);
    for (int k = 0; k < 6; k++) {
        float at = 1.0 * pow(1.55, float(k));
        if (at > distance) {
            break;
        }
        float size = 0.5 + at * 0.22;
        vec3 q = (cameraPosition + dir * at - drift) / size;
        vec3 cell = floor(q) + float(k) * 37.0;
        if (moteHash(cell) > 0.45) {
            continue;
        }
        vec3 centre = (floor(q) + 0.3 + 0.4 * vec3(moteHash(cell + 1.7), moteHash(cell + 4.3), moteHash(cell + 9.1)))
            * size + drift;
        vec3 toMote = centre - cameraPosition;
        float along = dot(toMote, dir);
        float off = length(toMote - dir * along);
        float radius = 0.018 + along * 0.004;
        float spot = 1.0 - smoothstep(radius * 0.3, radius, off);
        if (spot <= 0.0 || along > distance) {
            continue;
        }
        float lit = shaftPattern(centre, down) * sunAt(centre);
        sum += spot * (ambient * 2.0 + sunColor * lit * 0.6) * exp(-along * 0.08);
    }
    return sum;
}

// The water's surface seen from below at viewPos (view space) with wave normal up (view space, pointing out of the
// water). Inside the window (about 49 degrees from straight up) the whole world above shows, squeezed toward the
// window's rim and dimming there; outside it the surface is a mirror of the water below (total internal reflection).
// above is the picture without the water (colortex5), and haze the colour of the water between.
vec3 surfaceFromBelow(vec3 viewPos, vec3 up, sampler2D above, vec3 haze) {
    vec3 v = normalize(viewPos);
    vec3 r = refract(v, -up, WATER_IOR);
    vec3 mirrored = haze * 0.8;
    // The mirror shows the floor below where the screen holds it: only what lies under the surface, not the sky
    // or land the screen shows above it there.
    vec3 m = reflect(v, -up);
    vec4 mc = gbufferProjection * vec4(viewPos + m * 16.0, 1.0);
    vec2 muv = mc.xy / mc.w * 0.5 + 0.5;
    if (mc.w > 0.0 && muv.x > 0.0 && muv.x < 1.0 && muv.y > 0.0 && muv.y < 1.0) {
        float depth = texture2D(depthtex1, muv).r;
        vec4 p = gbufferProjectionInverse * vec4(vec3(muv, depth) * 2.0 - 1.0, 1.0);
        float height = (gbufferModelViewInverse * vec4(p.xyz / p.w - viewPos, 0.0)).y;
        if (depth < 1.0 && height < -0.5) {
            float edge = smoothstep(0.0, 0.1, min(min(muv.x, 1.0 - muv.x), min(muv.y, 1.0 - muv.y)));
            mirrored = mix(mirrored, mix(texture2D(above, muv).rgb, haze, 0.55), edge);
        }
    }
    if (dot(r, r) == 0.0) {
        return mirrored;
    }
    // Schlick's transmission for the way out, from the angle on the air side.
    float cosOut = max(dot(r, up), 0.0);
    float through = 1.0 - (0.02 + 0.98 * pow(1.0 - cosOut, 5.0));
    vec3 world = reflectedSky(r, 1.0);
    vec4 c = gbufferProjection * vec4(viewPos + r * 48.0, 1.0);
    vec2 uv = c.xy / c.w * 0.5 + 0.5;
    if (c.w > 0.0 && uv.x > 0.0 && uv.x < 1.0 && uv.y > 0.0 && uv.y < 1.0) {
        // Land the screen shows in that direction, above the water's surface (not the floor below it, and not the
        // sky, which the line above draws whole), faded out toward the screen's edge.
        float depth = texture2D(depthtex1, uv).r;
        vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
        float height = (gbufferModelViewInverse * vec4(p.xyz / p.w - viewPos, 0.0)).y;
        if (depth < 1.0 && height > 0.0) {
            float edge = smoothstep(0.0, 0.1, min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y)));
            world = mix(world, texture2D(above, uv).rgb, edge * smoothstep(0.0, 1.0, height));
        }
    }
    // Seen through the water above the eye, softened toward its colour.
    world = mix(world, haze * 2.0, 0.3);
    return mix(mirrored, world, through);
}
#endif
