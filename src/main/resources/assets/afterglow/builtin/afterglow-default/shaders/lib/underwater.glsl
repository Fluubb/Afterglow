#ifndef UNDERWATER_GLSL
#define UNDERWATER_GLSL
// The view from inside water, drawn in a deliberately stylised, blocky way: a few square columns of sunlight that
// stand still in the water, each slowly fading in, holding and fading out again before another appears somewhere
// else, glimmering with the light the waves focus, breaking where something shades them and fading out smoothly with
// depth; a few bright motes drifting in the light; the world above squeezed into the surface's window; and haze that
// is only as bright as the light in it, so the shade of a pier is one dark column and lit places far off stand out.
// Everything is worked out from the world position and the shadow map, with no per-frame noise, so it holds still on
// the screen; the floor the shafts fade above is eased over time (lib/eased.glsl). Needs lib/lighting.glsl and
// lib/water.glsl included and depthtex1 declared first.
#include "/lib/eased.glsl"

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
    return mix(1.0, causticGlow(causticEntry(world, toLight, waterSurfaceGuess())), amount * dayAmount() * (1.0 - rainStrength));
}

// The shafts: a few square columns of light, half a block to two blocks across (scaled by the underwater style and
// Shaft Size, never past their patch) and lined up with the half-block grid where they enter the water, standing still
// along the light. Their edges are crisp in the glass style and feathered inward by the others and by Shaft Edges. Each 3x3-block patch of the surface (taken at the
// surface's height, so the columns stay put however the camera moves) runs on its own slow cycle of half a minute or so; in each
// cycle it may hold one shaft, placed afresh, which fades in over a good ten seconds, holds, and fades out again.
const float SHAFT_CELL = 3.0;

// Where a point's light came in: the point carried back up along the light to the surface (world xz).
vec2 shaftEntry(vec3 p, vec3 down) {
    return p.xz + down.xz / min(down.y, -0.25) * (waterSurfaceGuess() - p.y);
}

// The column in a patch, as its square (min xy, max xy) where it enters, and its brightness; 0 for none.
vec4 shaftInCell(vec2 cell, out float strength) {
    float period = (26.0 + 16.0 * moteHash(vec3(cell, 3.0))) / max(agUnderShafts.z, 0.05);
    float age = frameTimeCounter / period + moteHash(vec3(cell, 7.0));
    float cycle = floor(age);
    float life = age - cycle;
    vec3 seed = vec3(cell, mod(cycle, 97.0) * 7.13 + 1.0);
    strength = 0.0;
    // Fewer in murky water, more in clear warm seas.
    if (moteHash(seed + 5.0) > 0.12 * clamp(agWaterMood.y, 0.25, 1.5)) {
        return vec4(0.0);
    }
    vec2 h = vec2(moteHash(seed + 9.0), moteHash(seed + 11.0));
    vec2 size = vec2(h.x < 0.35 ? 0.5 : (h.x < 0.75 ? 1.0 : 2.0), h.y < 0.35 ? 0.5 : (h.y < 0.75 ? 1.0 : 2.0));
    size = min(size * agUnderShafts.x, vec2(SHAFT_CELL));
    // On the half-block grid, and kept inside the patch when the size is not a whole number of half blocks.
    vec2 corner = cell * SHAFT_CELL + min(floor(vec2(moteHash(seed + 13.0), moteHash(seed + 17.0))
        * ((SHAFT_CELL - size) * 2.0 + 0.999)) * 0.5, SHAFT_CELL - size);
    float fade = smoothstep(0.0, 0.4, life) * (1.0 - smoothstep(0.6, 1.0, life));
    // Thin shafts are a little brighter, so they still read.
    strength = (0.6 + 0.4 * moteHash(seed + 19.0)) * fade * (size.x * size.y < 0.5 ? 1.4 : 1.0) * agWaterMood.y;
    return vec4(corner, corner + size);
}

// The water's surface (lib/water.glsl).
float surfaceHeight() {
    return waterSurfaceGuess();
}

// How much of a shaft's light is left at a point at a depth: dimmer the deeper it is, gone by about twenty blocks
// (further in clear water, much sooner in a swamp).
float shaftDepth(float depth) {
    depth /= agWaterMood.z * agUnderShafts.y;
    return exp(-depth * 0.05) * (1.0 - smoothstep(4.0, 22.0, depth));
}

// How much of a shaft's light reaches a point a depth below the surface: none where something above shades it, and
// fading out toward the floor below it, over a stretch that grows with how deep the water is there. A shaft in
// shallow water is short and softens a block or so above the ground; in deep water it thins out well before the
// floor. The floor is the first solid block the sun meets along the light, which the shadow map holds (water casts
// nothing into it); being read at every point, the fade follows the floor's slopes and steps smoothly.
float shaftReach(vec3 p, float depth) {
#ifdef SHADOWS
    vec4 clip = shadowProjection * (shadowModelView * vec4(p - cameraPosition, 1.0));
    clip.xy = distortShadow(clip.xy);
    clip.z *= SHADOW_Z_SCALE;
    vec3 s = clip.xyz * 0.5 + 0.5;
    if (s.x < 0.0 || s.x > 1.0 || s.y < 0.0 || s.y > 1.0) {
        return 1.0;
    }
    float lit = step(s.z - 0.0005, texture2D(shadowtex0, s.xy).r);
    if (lit <= 0.0) {
        return 0.0;
    }
    float below;
#ifdef EASED_WORLD
    // The floor as it has been lately (lib/eased.glsl), so a block placed or broken under a shaft lengthens or
    // shortens it over a moment instead of at once. Height above it, near enough the distance along the light.
    vec3 toLight = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    float floorHeight;
    if (easedFloor(causticEntry(p, toLight), floorHeight)) {
        below = max(p.y - floorHeight, 0.0);
    } else
#endif
    {
        // From shadow-map depth back to blocks along the light: the projection is orthographic.
        below = max(texture2D(shadowtex1, s.xy).r - s.z, 0.0) * 2.0 / SHADOW_Z_SCALE / abs(shadowProjection[2][2]);
    }
    return lit * smoothstep(0.0, max(1.5, (depth + below) * 0.45), below);
#else
    return 1.0;
#endif
}

// How far in from a shaft's edge its light is full (blocks on the surface): none in the glass style, up to half the
// shaft's narrower side at the softest. Inward, so a soft shaft never reaches past its patch.
float shaftFeather(vec4 square) {
    vec2 size = square.zw - square.xy;
    return agUnderLook.y * 0.5 * min(size.x, size.y);
}

// How much of a shaft's light a point entering the surface at e gets: 1 inside the square, 0 outside, and with a
// feather, rising from 0 at the edge to 1 that far in.
float shaftEdge(vec2 e, vec4 square, float feather) {
    if (feather <= 0.0) {
        return all(greaterThanEqual(e, square.xy)) && all(lessThan(e, square.zw)) ? 1.0 : 0.0;
    }
    vec2 in0 = e - square.xy;
    vec2 in1 = square.zw - e;
    return smoothstep(0.0, feather, min(min(in0.x, in0.y), min(in1.x, in1.y)));
}

// Whether a point's light came in through a shaft: its strength there, before depth and shade.
float shaftEntering(vec3 p, vec3 down) {
    vec2 e = shaftEntry(p, down);
    float strength;
    vec4 square = shaftInCell(floor(e / SHAFT_CELL), strength);
    return strength > 0.0 ? strength * shaftEdge(e, square, shaftFeather(square)) : 0.0;
}

// The shaft light at a point (for the motes).
float shaftAt(vec3 p, vec3 down) {
    float strength = shaftEntering(p, down);
    if (strength <= 0.0) {
        return 0.0;
    }
    float depth = max(surfaceHeight() - p.y, 0.0);
    return strength * shaftDepth(depth) * shaftReach(p, depth);
}

// The shafts' light gathered along the view from the eye over a distance (world direction dir). The view ray,
// carried up along the light to where its light came in, is a straight line on the surface: the patches it crosses
// are walked one by one, and the stretch of the ray inside each column is found exactly, so the shafts have clean
// edges with no stepping. Each stretch is lit by the shadow map, the depth and the glimmer at four points along it
// (eight for a feathered shaft, whose light also rises in from its edges).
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
                float feather = shaftFeather(square);
                int samples = feather > 0.0 ? 8 : 4;
                float part = (s1 - s0) / float(samples);
                for (int k = 0; k < 8; k++) {
                    if (k >= samples) {
                        break;
                    }
                    float t = s0 + (float(k) + 0.5) * part;
                    vec3 p = cameraPosition + dir * t;
                    float depth = max(surface - p.y, 0.0);
                    float edge = feather > 0.0 ? shaftEdge(e0 + e * t, square, feather) : 1.0;
                    sum += strength * part * edge * shaftReach(p, depth) * shaftDepth(depth)
                        * waterGlimmer(p, 0.8 * agUnderShafts.w);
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
// for at a few distances along the view. Each is a small square or disc facing the eye (by the underwater style or
// Mote Shape, sized by both), wandering a little on its own, with a short fading trail behind it the way it is going
// (as long as the style and Mote Trails say; none at 0), brighter where a shaft lights it. Returns the light they add.
vec3 underwaterMotes(vec3 dir, float distance, vec3 sunColor, vec3 ambient) {
    float t = frameTimeCounter;
    vec3 drift = vec3(0.12, 0.05, 0.08) * t;
    vec3 down = lightInWater();
    // The eye's right and up in the world, for the squares and their trails.
    vec3 right = mat3(gbufferModelViewInverse) * vec3(1.0, 0.0, 0.0);
    vec3 up = mat3(gbufferModelViewInverse) * vec3(0.0, 1.0, 0.0);
    vec3 sum = vec3(0.0);
    for (int k = 0; k < 6; k++) {
        float at = 1.0 * pow(1.55, float(k));
        if (at > distance) {
            break;
        }
        float size = 0.5 + at * 0.22;
        vec3 q = (cameraPosition + dir * at - drift) / size;
        vec3 cell = floor(q) + float(k) * 37.0;
        if (moteHash(cell) > 0.05 * agWaterMood.w) {
            continue;
        }
        // Its own slow wander, kept well inside its cell, and the way it is moving.
        float phase = moteHash(cell + 6.1) * 40.0;
        float rate = 0.5 + moteHash(cell + 2.9);
        vec3 wander = vec3(sin(t * rate + phase), 0.6 * sin(t * rate * 1.3 + phase * 1.7), cos(t * rate + phase)) * 0.1 * size;
        vec3 velocity = vec3(0.12, 0.05, 0.08)
            + vec3(cos(t * rate + phase), 0.78 * cos(t * rate * 1.3 + phase * 1.7), -sin(t * rate + phase)) * 0.1 * size * rate;
        vec3 centre = (floor(q) + 0.3 + 0.4 * vec3(moteHash(cell + 1.7), moteHash(cell + 4.3), moteHash(cell + 9.1)))
            * size + drift + wander;
        vec3 toMote = centre - cameraPosition;
        float along = dot(toMote, dir);
        if (along <= 0.0 || along > distance) {
            continue;
        }
        // Where the view passes it, on the plane facing the eye, in the eye's right and up.
        vec3 offset = dir * along - toMote;
        vec2 o = vec2(dot(offset, right), dot(offset, up));
        // The trail: where it was over the last moment, short and fading fast.
        // With no trail m is 0, and the guard below keeps back at 0.
        vec2 m = -vec2(dot(velocity, right), dot(velocity, up)) * 0.35 * agUnderLook.w;
        float back = dot(m, m) > 1e-6 ? clamp(dot(o, m) / dot(m, m), 0.0, 1.0) : 0.0;
        vec2 d = abs(o - m * back);
        // Half the square's side, narrowing along the trail.
        float extent = (0.012 + along * 0.004) * (1.0 - back * 0.5) * agUnderMedium.w;
        // Squares or discs, with a soft edge a fraction of their size.
        float r = mix(max(d.x, d.y), length(d), agUnderLook.z);
        float square = 1.0 - smoothstep(extent * 0.7, extent, r);
        float glow = (1.0 - smoothstep(extent, extent * 1.8, r)) * 0.08;
        float shown = (square + glow) * (back > 0.0 ? 0.45 * (1.0 - back) * (1.0 - back) : 1.0);
        if (shown <= 0.0) {
            continue;
        }
        float glint = 0.7 + 0.5 * sin(t * (0.8 + moteHash(cell + 2.9)) + moteHash(cell + 6.1) * 40.0);
        float lit = shaftAt(centre, down);
        sum += shown * glint * (ambient * 5.0 + sunColor * (0.05 + lit * 1.3)) * exp(-along * 0.07 * agWaterMood.x);
    }
    return sum;
}

// Where a shaft comes in through the surface, seen from below at a point of it (world): a brighter square there,
// which glimmers as the shaft does.
float shaftOnSurface(vec3 world) {
    return shaftEntering(world, lightInWater()) * waterGlimmer(world, 0.8 * agUnderShafts.w);
}

// The water's surface seen from below at viewPos (view space) with wave normal up (view space, pointing out of the
// water). Inside the window (about 49 degrees from straight up) the whole world above shows, squeezed toward the
// window's rim and dimming there; outside it the surface is a mirror of the water below (total internal reflection).
// above is the picture without the water (colortex5), and haze the colour of the water between. The underwater style
// and the Surface From Below controls set how clearly the world shows (agUnderWindow.x), how bright the mirror is (y)
// and how soft the window's rim is (z): with a soft rim the window fades in from it, and a hazy glow of the sky lies
// across the rim on both sides. With z at 0 (glass) the rim is the hard edge it always was.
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
    mirrored *= agUnderWindow.y;
    // The glow across a soft rim: strongest at the critical angle (cosine 0.661 from the normal for water), gone a
    // little way either side, so it joins the mirror and the window without a seam.
    float soft = agUnderWindow.z;
    float glow = 0.0;
    vec3 rimSky = vec3(0.0);
    if (soft > 0.0) {
        glow = 0.5 * soft * (1.0 - smoothstep(0.0, 0.3 * soft, abs(dot(v, up) - 0.661)));
        rimSky = mix(reflectedSky(normalize(v + up * 0.3), 1.0), haze * 2.0, 0.5);
    }
    if (dot(r, r) == 0.0) {
        return mix(mirrored, rimSky, glow);
    }
    // Schlick's transmission for the way out, from the angle on the air side.
    float cosOut = max(dot(r, up), 0.0);
    float through = 1.0 - (0.02 + 0.98 * pow(1.0 - cosOut, 5.0));
    if (soft > 0.0) {
        through *= smoothstep(0.0, soft * 0.35, cosOut);
    }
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
    world = mix(world, haze * 2.0, clamp(0.3 / agUnderWindow.x, 0.0, 0.9));
    return mix(mix(mirrored, world, through), rimSky, glow);
}
#endif
