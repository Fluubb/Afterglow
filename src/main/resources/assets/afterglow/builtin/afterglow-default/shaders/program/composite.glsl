#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/sky.glsl"
#include "/lib/rain.glsl"
#include "/lib/reflect.glsl"
#include "/lib/water.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
// The picture before the water was drawn (deferred1).
uniform sampler2D colortex5;
#include "/lib/lighting.glsl"
#include "/lib/underwater.glsl"
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
// The sunlight along each view ray, from deferred, in its green channel.
uniform sampler2D colortex6;
#endif
varying vec2 texcoord;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

vec3 toScreen(vec3 viewPos) {
    vec4 clip = gbufferProjection * vec4(viewPos, 1.0);
    return clip.xyz / clip.w * 0.5 + 0.5;
}

// The distance along the view axis to what the depth buffer holds at a depth.
float linearDepth(float depth) {
    float z = depth * 2.0 - 1.0;
    return -(gbufferProjectionInverse[2].z * z + gbufferProjectionInverse[3].z)
        / (gbufferProjectionInverse[2].w * z + gbufferProjectionInverse[3].w);
}

#if WATER_REFLECTIONS > 0
// A place on the screen's border as one number running once round it, each edge a length of 1: the bottom edge left
// to right from 0, then up the right, along the top right to left, and down the left back to 4.
float borderPlace(vec2 uv) {
    vec2 c = abs(uv - 0.5);
    if (c.y >= c.x) {
        return uv.y < 0.5 ? uv.x : 3.0 - uv.x;
    }
    return uv.x > 0.5 ? 1.0 + uv.y : 4.0 - uv.y;
}

// The point on the border, just inside the screen, at a place given by borderPlace (any number: it wraps round).
vec2 borderUv(float place) {
    place = mod(place, 4.0);
    vec2 uv = place < 1.0 ? vec2(place, 0.0)
        : place < 2.0 ? vec2(1.0, place - 1.0)
        : place < 3.0 ? vec2(3.0 - place, 1.0)
        : vec2(0.0, 4.0 - place);
    return clamp(uv, 0.004, 0.996);
}

// Follows the reflected ray across the screen, in even steps from where it starts to where it leaves the screen (or
// the view), and tests it against the depth buffer: however near the water, the ray reaches whatever the screen
// shows in its way. Depth along the line is exact, since z / w and 1 / w change linearly on the screen. A ray that
// passes well behind something has gone past it, not into it, and goes on. Alpha 0 when nothing is hit.
vec4 screenReflection(vec3 viewPos, vec3 dir) {
    const int STEPS = WATER_REFLECTIONS == 1 ? 16 : 40;
    float reach = far * 2.0;
    if (dir.z > 0.0) {
        // Toward the camera: stop short of the near plane.
        reach = min(reach, (-near * 2.0 - viewPos.z) / dir.z);
    }
    vec3 endPos = viewPos + dir * reach;
    vec4 c0 = gbufferProjection * vec4(viewPos, 1.0);
    vec4 c1 = gbufferProjection * vec4(endPos, 1.0);
    float k0 = 1.0 / c0.w;
    float k1 = 1.0 / c1.w;
    vec2 s0 = c0.xy * k0 * 0.5 + 0.5;
    vec2 d = c1.xy * k1 * 0.5 + 0.5 - s0;
    // Where the line leaves the screen.
    float tMax = 1.0;
    if (d.x > 0.0) tMax = min(tMax, (1.0 - s0.x) / d.x); else if (d.x < 0.0) tMax = min(tMax, -s0.x / d.x);
    if (d.y > 0.0) tMax = min(tMax, (1.0 - s0.y) / d.y); else if (d.y < 0.0) tMax = min(tMax, -s0.y / d.y);
    float z0 = viewPos.z * k0;
    float z1 = endPos.z * k1;
    float previousT = 0.0;
    float previousRay = -viewPos.z;
    for (int i = 1; i <= STEPS; i++) {
        // A little closer together near the start, where nearby things take few pixels to pass.
        float t = tMax * pow(float(i) / float(STEPS), 1.4);
        vec2 uv = s0 + d * t;
        float ray = -mix(z0, z1, t) / mix(k0, k1, t);
        float raw = texture2D(depthtex1, uv).r;
        float scene = linearDepth(raw);
        // The hand (merged into the depth for composites) is not in the world to be reflected.
        if (ray > scene && raw < 1.0 && scene > 1.5) {
            float thickness = (ray - previousRay) * 2.0 + 0.3 + scene * 0.01;
            if (ray - scene < thickness) {
                // Halve the last step a few times to find where the ray crossed the surface.
                float a = previousT;
                float b = t;
                for (int j = 0; j < 5; j++) {
                    float m = 0.5 * (a + b);
                    vec2 q = s0 + d * m;
                    if (-mix(z0, z1, m) / mix(k0, k1, m) > linearDepth(texture2D(depthtex1, q).r)) {
                        b = m;
                    } else {
                        a = m;
                    }
                }
                uv = s0 + d * b;
                // Shown in full right up to the screen's edge: a ray that leaves the screen instead carries on the
                // colour along that edge (below), so hit and miss meet without a seam.
                vec3 seen = texture2D(colortex0, uv).rgb;
                // A ray that meets a surface from behind (the underside of a ledge at eye height, whose top is what
                // the screen shows) sees a side that is not on screen and lies in its own shade: darken it rather than
                // show the lit side. Where water lies over the hit, colortex1 holds the water's normal instead.
                bool underWater = floor(texture2D(colortex2, uv).r * 255.0 + 0.5) == float(MAT_WATER);
                if (!underWater && dot(decodeNormal(texture2D(colortex1, uv).rg), dir) > 0.1) {
                    seen *= 0.15;
                }
                return vec4(seen, 1.0);
            }
        }
        previousT = t;
        previousRay = ray;
    }
    // The ray left the screen without hitting anything shown. If what the screen shows along that edge is solid and
    // not far behind the ray (a cliff that runs on past the edge), the ray most likely meets it: carry its colour on.
    // Read at several points along the edge, so where the edge passes from land to sky the reflection fades instead
    // of breaking off in a line. Sky along the edge is not solid, so a ray out into open sky still shows the sky.
    // Neither is water: the depth read here lies under it, and the colour shown there is the water's own surface.
    // The reads follow the screen's border round its corners, so rays either side of a corner, leaving by different
    // edges, read the same pixels and show no seam between them.
    if (tMax < 1.0) {
        float place = borderPlace(s0 + d * tMax);
        vec3 sum = vec3(0.0);
        float found = 0.0;
        for (int i = -5; i <= 5; i++) {
            vec2 uv = borderUv(place + float(i) * 0.025);
            float raw = texture2D(depthtex1, uv).r;
            float scene = linearDepth(raw);
            bool water = floor(texture2D(colortex2, uv).r * 255.0 + 0.5) == float(MAT_WATER);
            if (raw < 1.0 && scene > 1.5 && !water) {
                // Land far beyond the ray still most likely stands in its way further on (a hill that rises past
                // the edge): it counts, a little less, so the reflection does not break off where the edge passes
                // from a near cliff to a far hill.
                float w = 1.0 - 0.4 * smoothstep(0.0, 0.5, max(scene - previousRay, 0.0) / scene);
                sum += texture2D(colortex0, uv).rgb * w;
                found += w;
            }
        }
        if (found > 0.0) {
            return vec4(sum / found, found / 11.0);
        }
    }
    return vec4(0.0);
}
#endif

#if !defined NETHER && !defined END
// How much the sunlight the waves focus brightens the ground under the water at groundView, or dims it between the
// bright lines, as a share of its light: below 0 dims. normal is the ground's (view space); below is how deep under
// the surface it lies.
float causticLight(vec3 groundView, vec3 normal, float below, float skyLight) {
    if (below <= 0.0) {
        return 0.0;
    }
    vec3 ground = (gbufferModelViewInverse * vec4(groundView, 1.0)).xyz + cameraPosition;
    // The pattern is cast along the light from a fixed height, so it stays put on the world wherever the camera is
    // and lies the same way on the floor and up the faces it reaches.
    vec2 entry = causticEntry(ground, mat3(gbufferModelViewInverse) * normalize(shadowLightPosition));
#ifdef SHADOWS
    // Read from just off the surface with a bias, as its shadow is: read at the surface itself, the floor would
    // shade itself in bands that sweep about as the camera moves.
    vec3 sp;
    float bias;
    float sun = shadowCoord(groundView, normal, sp, bias) ? step(sp.z - bias, texture2D(shadowtex0, sp.xy).r) : 1.0;
#else
    float sun = shadowFromSkyLight(skyLight);
#endif
    // Only on faces the light falls on: a face edge-on to it would stretch the pattern into streaks. None at the
    // very edge, where the water is too thin to focus anything, and fading in deep water.
    float facing = smoothstep(0.25, 0.7, dot(normal, normalize(shadowLightPosition)));
    float strength = dayAmount() * (1.0 - rainStrength) * sun * facing * smoothstep(0.0, 0.6, below)
        * exp(-below * 0.12);
    return (caustics(entry) - 0.35) * 0.9 * strength * agWaterMix.y;
}
#endif

#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
// The sunlight deferred found along the view ray, its 4x4 pattern averaged out: four filtered reads, each halfway
// between four texels and so their mean, together covering the 4x4 block from two texels left and below.
float rayLight() {
    vec2 px = 1.0 / vec2(viewWidth, viewHeight);
    return 0.25 * (texture2D(colortex6, texcoord + vec2(-1.5, -1.5) * px).g
        + texture2D(colortex6, texcoord + vec2(0.5, -1.5) * px).g
        + texture2D(colortex6, texcoord + vec2(-1.5, 0.5) * px).g
        + texture2D(colortex6, texcoord + vec2(0.5, 0.5) * px).g);
}

// Light scattered toward the eye by the air between it and what it sees: deferred marched the view ray through the
// shadow map, so beams form where trees, cliffs or cave mouths block the sun. Strongest looking toward the sun, and
// around sunrise and sunset.
vec3 volumetricLight(vec3 viewPos) {
    float lit = rayLight();
    float distance = min(length(viewPos), shadowDistance * 0.9);
    vec3 dir = normalize(viewPos);
    // Henyey-Greenstein with g = 0.65: most of the light goes on forward, toward an eye looking at the sun.
    const float G = 0.65;
    float cosine = dot(dir, normalize(shadowLightPosition));
    float phase = (1.0 - G * G) / (12.566 * pow(1.0 + G * G - 2.0 * G * cosine, 1.5));
    float density = isEyeInWater == 1 ? 0.04 : 0.002 * (1.0 + 1.5 * duskAmount()) * (1.0 - 0.8 * rainStrength);
    vec3 tint = isEyeInWater == 1 ? vec3(0.2, 0.6, 0.7) * agWaterTint : vec3(1.0);
    return directLight() * tint * lit * phase * 0.5 * (1.0 - exp(-distance * density)) * agFogDensity * agAirMix.x;
}
#endif

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    float depth0 = texture2D(depthtex0, texcoord).r;
    float depth1 = texture2D(depthtex1, texcoord).r;
    float material = floor(texture2D(colortex2, texcoord).r * 255.0 + 0.5);
    bool water = material == float(MAT_WATER) && depth0 < depth1 + 0.00001;
#if WATER_REFLECTIONS > 0
    // Puddles reflect the scene too: deferred found the same puddles from the same values.
    if (!water && wetness > 0.0 && depth0 == depth1 && depth0 < 1.0) {
        vec4 data = texture2D(colortex1, texcoord);
        vec3 viewPos = viewPosition(texcoord, depth0);
        vec3 worldPos = (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + cameraPosition;
        float puddle = puddleAmount(worldPos, mat3(gbufferModelViewInverse) * decodeNormal(data.rg), data.a);
        if (puddle > 0.0) {
            // deferred already shows the sky in the puddle: where the ray finds the scene, swap the one for the other.
            vec3 n = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
            vec3 v = normalize(viewPos);
            vec3 r = reflect(v, n);
            vec4 hit = screenReflection(viewPos, r);
            float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, n), 0.0), 5.0);
            float shown = fresnel * (wetAmount(data.a) * 0.3 + puddle * 0.7);
            color += (hit.rgb - skyColor(r) * agSkyStrength) * hit.a * shown;
        }
    }
#endif
    if (water && isEyeInWater != 1) {
        vec3 viewPos = viewPosition(texcoord, depth0);
        vec4 data = texture2D(colortex1, texcoord);
        // gbuffers_water left its normal and, in colortex2, the way it runs and its own alpha. On the water's top the waves are worked out
        // again here from the position: the stored normal has only 8 bits, and in a grazing view its steps throw the
        // reflected rays about in bands.
        vec3 n = decodeNormal(data.rg);
        vec4 surface = texture2D(colortex2, texcoord);
        vec2 slope = vec2(0.0);
        vec3 up = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
        if (dot(n, up) > 0.5) {
            vec3 worldPos = (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + cameraPosition;
            vec2 ripple = rippleSlope(worldPos, length(viewPos));
            slope = waterSlope(worldPos, length(viewPos), surface.gb * 2.0 - 1.0);
            n = mat3(gbufferModelView) * reflectionNormal(slope, ripple, length(viewPos));
            slope += ripple;
        }
#ifdef WATER_REFRACTION
        // What shows through is shifted by the waves alone (flat water shifts nothing), by as much as light bends
        // through the water between the surface and the ground, seen from this far away. gbuffers_water blended
        // the straight view in at 1 - alpha; the bent one takes its place. A bent read that lands on something in
        // front of the water would pull that into it: the straight one stays there.
        vec3 tilt = mat3(gbufferModelView) * vec3(slope.x, 0.0, slope.y);
        float thickness = clamp(length(viewPosition(texcoord, depth1)) - length(viewPos), 0.0, 4.0);
        vec2 shift = vec2(tilt.x * gbufferProjection[0][0], tilt.y * gbufferProjection[1][1])
            * thickness * 0.125 / max(-viewPos.z, 0.5);
        vec2 bent = clamp(texcoord + shift, 0.0, 1.0);
        if (texture2D(depthtex1, bent).r < depth0) {
            bent = texcoord;
        }
        color += (texture2D(colortex5, bent).rgb - texture2D(colortex5, texcoord).rgb) * (1.0 - surface.a);
#endif
#if !defined NETHER && !defined END
        // Light focused by the waves on the ground seen through the water: what shows through is the 1 - alpha share.
        if (dot(n, up) > 0.5 && depth1 < 1.0) {
            // colortex1 holds the water's own values here; the ground's normal is not known, so it is taken as
            // facing up, as a lake's floor mostly does.
            vec3 groundView = viewPosition(texcoord, depth1);
            float below = (gbufferModelViewInverse * vec4(viewPos - groundView, 0.0)).y;
            color += color * (1.0 - surface.a) * causticLight(groundView, up, below, data.a);
        }
#endif
#if WATER_REFLECTIONS > 0
        // gbuffers_water already shows the sky in the water: where the ray finds the scene, swap the one for the
        // other, by the same amount.
        vec3 v = normalize(viewPos);
        vec3 r = reflect(v, n);
        vec4 hit = screenReflection(viewPos, r);
        color += (hit.rgb - reflectedSky(r, data.a)) * hit.a * waterFresnel(v, n);
#endif
    }
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
    // Under water, the stylised shafts below take their place.
    if (isEyeInWater != 1) {
        color += volumetricLight(viewPosition(texcoord, depth0));
    }
#endif
    if (isEyeInWater == 1) {
        vec3 seen = viewPosition(texcoord, depth0);
        float d = length(seen);
        vec3 dir = mat3(gbufferModelViewInverse) * normalize(seen);
        float eyeSky = float(eyeBrightnessSmooth.y) / 240.0;
        // The haze is only as bright as the light that reaches the water it is in: in the shade of a cliff or an
        // overhang it is dark, and the lit water and floor beyond it show clearly.
#if !defined NETHER && !defined END && defined SHADOWS && VOLUMETRIC_LIGHT > 0
        // deferred marched the view through the shadow map and the light the waves focus, finely and with no bands.
        float lit = rayLight() * 2.5;
#elif !defined NETHER && !defined END
        float lit = litWater(dir, d);
#else
        float lit = 0.0;
#endif
        vec3 haze = underwaterColor(eyeSky) * mix(0.18, 1.0, lit);
        if (water) {
            // The surface from below: its window onto the world above, and the mirror around it.
            vec3 up = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
            if (abs(dot(decodeNormal(texture2D(colortex1, texcoord).rg), up)) > 0.5) {
                vec3 worldPos = (gbufferModelViewInverse * vec4(seen, 1.0)).xyz + cameraPosition;
                vec2 slope = waterSlope(worldPos, d, texture2D(colortex2, texcoord).gb * 2.0 - 1.0);
                color = surfaceFromBelow(seen, mat3(gbufferModelView) * waterNormal(slope), colortex5, haze);
#if !defined NETHER && !defined END && VOLUMETRIC_LIGHT > 0
                // Where a shaft comes in, the surface is lit from above: a brighter square, shaded as the shaft is.
                // Seen from below at a slant the square would cap the shaft like a lid, so it shows only looking up.
                color += directLight() * vec3(0.55, 0.9, 1.0) * agWaterTint * shaftOnSurface(worldPos)
                    * sunAt(worldPos - vec3(0.0, 0.2, 0.0)) * 0.12 * (0.4 + 0.6 * eyeSky) * smoothstep(0.5, 0.9, dir.y);
#endif
            }
        }
#if !defined NETHER && !defined END
        // Seen from inside the water, everything solid is under it. How deep is not known here: the sky light,
        // which water takes down a level a block, stands in for it.
        if (depth1 < 1.0 && !water) {
            vec4 ground = texture2D(colortex1, texcoord);
            color += color * causticLight(viewPosition(texcoord, depth1), decodeNormal(ground.rg),
                1.0 + (1.0 - ground.a) * 15.0, ground.a);
        }
#endif
        // Water takes red out of the light first, then green: far things turn blue-green before they fade. Thicker
        // water (a swamp, a river) closes in sooner.
        color *= exp(-d * vec3(0.07, 0.022, 0.018) * agWaterMood.x);
        color = mix(color, haze, 1.0 - exp(-d * 0.04 * agWaterMood.x));
#if !defined NETHER && !defined END
        vec3 sunInWater = directLight() * vec3(0.55, 0.9, 1.0) * agWaterTint * mix(vec3(1.0), agWaterColor, 0.5);
#if VOLUMETRIC_LIGHT > 0
        color += sunInWater * shaftsAlong(dir, d) * 0.05 * (0.4 + 0.6 * eyeSky);
#endif
        color += underwaterMotes(dir, d, sunInWater, haze);
#endif
    } else if (isEyeInWater == 2) {
        // In lava: a glowing orange that closes in within a block or two.
        float d = length(viewPosition(texcoord, depth0));
        color = mix(color, vec3(1.6, 0.42, 0.06), clamp(0.55 + 0.45 * (1.0 - exp(-d * 0.9)), 0.0, 1.0));
    } else if (isEyeInWater == 3) {
        // In powder snow: white, with a little left close by.
        float d = length(viewPosition(texcoord, depth0));
        color = mix(color, vec3(0.7, 0.75, 0.8), clamp(0.5 + 0.5 * (1.0 - exp(-d * 1.5)), 0.0, 1.0));
    }
    float dim = max(blindness, darknessFactor);
    if (dim > 0.0) {
        float d = length(viewPosition(texcoord, depth0));
        color *= mix(1.0, exp(-d * 0.35), dim);
    }
    gl_FragData[0] = vec4(color, 1.0);
}
