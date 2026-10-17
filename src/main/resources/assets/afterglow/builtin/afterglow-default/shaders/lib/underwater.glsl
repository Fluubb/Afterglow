#ifndef UNDERWATER_GLSL
#define UNDERWATER_GLSL
// The view from inside water, drawn in a deliberately stylised, blocky way: a few square columns of sunlight that
// stand still in the water, each slowly fading in, holding and fading out again before another appears somewhere
// else, glimmering with the light the waves focus, breaking where something shades them and fading out smoothly with
// depth; a few bright motes drifting in the light; the world above squeezed into the surface's window; and haze that
// is only as bright as the light in it, so the shade of a pier is one dark column and lit places far off stand out.
// Everything is worked out from the world position and the shadow map, with no per-frame noise, so it holds still on
// the screen. Needs lib/lighting.glsl and lib/water.glsl included and depthtex1 declared first.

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

float moteHash(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.x + p.y) * p.z);
}

// How much the light the waves focus makes the water at a point glimmer: around 1, brighter where the caustics on
// the floor would be bright. None at night or in the rain, when there is no sun to focus.
float waterGlimmer(vec3 world, float amount) {
    vec3 toLight = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    return mix(1.0, causticGlow(causticEntry(world, toLight)), amount * dayAmount() * (1.0 - rainStrength));
}

// The shafts: a few square columns of light, half a block to two blocks across and lined up with the half-block grid
// where they enter the water, standing still along the light. Each 3x3-block patch of the surface (taken at sea
// level, so the columns stay put however the camera moves) runs on its own slow cycle of half a minute or so; in each
// cycle it may hold one shaft, placed afresh, which fades in over a good ten seconds, holds, and fades out again.
const float SHAFT_CELL = 3.0;

// Where a point's light came in: the point carried back up along the light to sea level (world xz).
vec2 shaftEntry(vec3 p, vec3 down) {
    return p.xz + down.xz / min(down.y, -0.25) * (64.0 - p.y);
}

// The column in a patch, as its square (min xy, max xy) where it enters, and its brightness; 0 for none.
vec4 shaftInCell(vec2 cell, out float strength) {
    float period = 26.0 + 16.0 * moteHash(vec3(cell, 3.0));
    float age = frameTimeCounter / period + moteHash(vec3(cell, 7.0));
    float cycle = floor(age);
    float life = age - cycle;
    vec3 seed = vec3(cell, mod(cycle, 97.0) * 7.13 + 1.0);
    strength = 0.0;
    if (moteHash(seed + 5.0) > 0.12) {
        return vec4(0.0);
    }
    vec2 h = vec2(moteHash(seed + 9.0), moteHash(seed + 11.0));
    vec2 size = vec2(h.x < 0.35 ? 0.5 : (h.x < 0.75 ? 1.0 : 2.0), h.y < 0.35 ? 0.5 : (h.y < 0.75 ? 1.0 : 2.0));
    vec2 corner = cell * SHAFT_CELL
        + floor(vec2(moteHash(seed + 13.0), moteHash(seed + 17.0)) * ((SHAFT_CELL - size) * 2.0 + 0.999)) * 0.5;
    float fade = smoothstep(0.0, 0.4, life) * (1.0 - smoothstep(0.6, 1.0, life));
    // Thin shafts are a little brighter, so they still read.
    strength = (0.6 + 0.4 * moteHash(seed + 19.0)) * fade * (size.x * size.y < 0.5 ? 1.4 : 1.0);
    return vec4(corner, corner + size);
}

// The water's surface, judged from the light at the eye (water takes the sky light down a level a block), and never
// below sea level, so in the sea it does not move while the player swims about.
float surfaceHeight() {
    return max(63.9, cameraPosition.y + (1.0 - float(eyeBrightnessSmooth.y) / 240.0) * 15.0);
}

// How much of a shaft's light is left at a point at a depth: dimmer the deeper it is, gone by about twenty blocks.
float shaftDepth(float depth) {
    return exp(-depth * 0.05) * (1.0 - smoothstep(4.0, 22.0, depth));
}

// Whether a point's light came in through a shaft: its strength there, before depth and shade.
float shaftEntering(vec3 p, vec3 down) {
    vec2 e = shaftEntry(p, down);
    float strength;
    vec4 square = shaftInCell(floor(e / SHAFT_CELL), strength);
    bool inside = all(greaterThanEqual(e, square.xy)) && all(lessThan(e, square.zw));
    return inside ? strength : 0.0;
}

// The shaft light at a point (for the motes).
float shaftAt(vec3 p, vec3 down) {
    return shaftEntering(p, down) * shaftDepth(max(surfaceHeight() - p.y, 0.0));
}

// The shafts' light gathered along the view from the eye over a distance (world direction dir). The view ray,
// carried up along the light to where its light came in, is a straight line on the surface: the patches it crosses
// are walked one by one, and the stretch of the ray inside each column is found exactly, so the shafts have clean
// edges with no stepping. Each stretch is lit by the shadow map, the depth and the glimmer at four points along it.
float shaftsAlong(vec3 dir, float distance) {
    vec3 down = lightInWater();
    float surface = surfaceHeight();
    float reach = min(distance, 32.0);
    vec2 e0 = shaftEntry(cameraPosition, down);
    vec2 e = shaftEntry(cameraPosition + dir, down) - e0;
    vec2 cell = floor(e0 / SHAFT_CELL);
    vec2 stepSign = vec2(e.x >= 0.0 ? 1.0 : -1.0, e.y >= 0.0 ? 1.0 : -1.0);
    vec2 safe = vec2(abs(e.x) > 1e-5 ? e.x : 1e-5 * stepSign.x, abs(e.y) > 1e-5 ? e.y : 1e-5 * stepSign.y);
    vec2 next = ((cell + max(stepSign, 0.0)) * SHAFT_CELL - e0) / safe;
    vec2 delta = SHAFT_CELL / abs(safe);
    float enter = 0.0;
    float sum = 0.0;
    for (int i = 0; i < 24; i++) {
        float leave = min(min(next.x, next.y), reach);
        float strength;
        vec4 square = shaftInCell(cell, strength);
        if (strength > 0.0) {
            // Where on the ray it is inside the square, on each axis, kept to this patch's stretch.
            vec2 a = (square.xy - e0) / safe;
            vec2 b = (square.zw - e0) / safe;
            vec2 lo = min(a, b);
            vec2 hi = max(a, b);
            float s0 = max(max(lo.x, lo.y), enter);
            float s1 = min(min(hi.x, hi.y), leave);
            if (s1 > s0) {
                float part = (s1 - s0) / 4.0;
                for (int k = 0; k < 4; k++) {
                    vec3 p = cameraPosition + dir * (s0 + (float(k) + 0.5) * part);
                    sum += strength * part * sunAt(p) * shaftDepth(max(surface - p.y, 0.0)) * waterGlimmer(p, 0.8);
                }
            }
        }
        if (leave >= reach) {
            break;
        }
        enter = leave;
        if (next.x < next.y) {
            next.x += delta.x;
            cell.x += stepSign.x;
        } else {
            next.y += delta.y;
            cell.y += stepSign.y;
        }
    }
    return 1.0 - exp(-sum * 0.3);
}

// How much of the water along the view is in sunlight, from a few points: haze in shade is dark, so what is lit
// beyond it shows clearly. Only used without light shafts; with them deferred marches the view far more finely.
float litWater(vec3 dir, float distance) {
    float reach = min(distance, 32.0);
    float lit = 0.0;
    for (int i = 0; i < 4; i++) {
        lit += sunAt(cameraPosition + dir * (float(i) + 0.5) / 4.0 * reach);
    }
    return lit / 4.0;
}

// Motes drifting in the water: a few, at most one in each cell of a grid fixed in the (slowly drifting) water, looked
// for at a few distances along the view. Each is a bright point in a soft glow, brighter still where a shaft lights
// it. Returns the light they add.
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
        if (moteHash(cell) > 0.1) {
            continue;
        }
        vec3 centre = (floor(q) + 0.3 + 0.4 * vec3(moteHash(cell + 1.7), moteHash(cell + 4.3), moteHash(cell + 9.1)))
            * size + drift;
        vec3 toMote = centre - cameraPosition;
        float along = dot(toMote, dir);
        float off = length(toMote - dir * along);
        float radius = 0.018 + along * 0.006;
        float spot = 1.0 - smoothstep(radius * 0.25, radius, off);
        // The glow stays well inside the mote's cell, which is all that is looked at for it.
        float glow = (1.0 - smoothstep(radius * 0.8, radius * 2.2, off)) * 0.3;
        if (spot + glow <= 0.0 || along > distance) {
            continue;
        }
        // Each glints now and then as it turns.
        float glint = 0.7 + 0.5 * sin(frameTimeCounter * (0.8 + moteHash(cell + 2.9)) + moteHash(cell + 6.1) * 40.0);
        float lit = shaftAt(centre, down) * sunAt(centre);
        sum += (spot + glow) * glint * (ambient * 5.0 + sunColor * (0.05 + lit * 1.3)) * exp(-along * 0.07);
    }
    return sum;
}

// Where a shaft comes in through the surface, seen from below at a point of it (world): a brighter square there,
// which glimmers as the shaft does.
float shaftOnSurface(vec3 world) {
    return shaftEntering(world, lightInWater()) * waterGlimmer(world, 0.8);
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
