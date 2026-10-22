#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/sky.glsl"
#include "/lib/rain.glsl"
#include "/lib/reflect.glsl"
#include "/lib/fog.glsl"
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
#include "/lib/voxels.glsl"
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

#if REFLECTIONS > 0
// How far from the screen's middle, in screen widths and heights, a ray is followed: a little past the edge, where
// the edge's own pixels are read, so the fade toward the edge ends beyond it rather than on it. Off the screen there
// is nothing to reflect: a ray that gets this far is a miss and shows the sky. As Complementary Reimagined does.
const vec2 REFLECTION_REACH = vec2(0.6, 0.55);

// A read clamped to the screen, for a ray followed past its edge.
vec2 onScreen(vec2 uv) {
    return clamp(uv, 0.001, 0.999);
}

// How much of a hit at uv is shown: all of it over most of the screen, falling steeply in the last stretch toward the
// edge (more slowly at the sides) and to nothing at REFLECTION_REACH. A bright reflection falls sooner, so the fade
// reads as the reflection thinning out rather than as a pale band. After Complementary Reimagined.
float edgeFade(vec2 uv, vec3 seen) {
    vec2 c = abs(uv - 0.5) / REFLECTION_REACH;
    vec2 e = c * c;
    e *= e;
    e *= e;
    e.x *= e.x;
    float border = clamp(1.0 - pow(max(c.x, c.y), 50.0), 0.0, 1.0);
    float luma = dot(seen, vec3(0.2126, 0.7152, 0.0722));
    return border * pow(max((1.0 - e.x) * (1.0 - e.y), 0.0), 2.0 + 3.0 * luma / (1.0 + luma));
}

// Follows the reflected ray across the screen, in even steps from where it starts to where it leaves the screen (or
// the view), and tests it against the depth buffer: however near the water, the ray reaches whatever the screen
// shows in its way. Depth along the line is exact, since z / w and 1 / w change linearly on the screen. A ray that
// passes far behind something has gone past it, not into it, and goes on; how far counts as far grows with the
// distance, as Minecraft's land is solid behind what the screen shows. Alpha 0 when nothing is hit.
// hitDistance is how far along the ray the hit lies (very far when not known). unsure says the screen could not
// truly see what the ray meets: it met a surface from behind (the underside of a pier seen from above), something
// stood in front of the hit, or the ray passed behind something on the way (a block the camera cannot see may lie
// there) or ended behind it; the copy of the world, where there is one, knows better.
vec4 screenReflection(vec3 viewPos, vec3 dir, out float hitDistance, out bool unsure) {
    hitDistance = 1e9;
    unsure = false;
    const int STEPS = SCREEN_REFLECTION_STEPS;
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
    // Where the line passes REFLECTION_REACH.
    vec2 low = 0.5 - REFLECTION_REACH;
    vec2 high = 0.5 + REFLECTION_REACH;
    float tMax = 1.0;
    if (d.x > 0.0) tMax = min(tMax, (high.x - s0.x) / d.x); else if (d.x < 0.0) tMax = min(tMax, (low.x - s0.x) / d.x);
    if (d.y > 0.0) tMax = min(tMax, (high.y - s0.y) / d.y); else if (d.y < 0.0) tMax = min(tMax, (low.y - s0.y) / d.y);
    float z0 = viewPos.z * k0;
    float z1 = endPos.z * k1;
    float previousT = 0.0;
    float previousRay = -viewPos.z;
    vec2 lastUv = s0;
    bool hidden = false;
    bool passedBehind = false;
    for (int i = 1; i <= STEPS; i++) {
        // A little closer together near the start, where nearby things take few pixels to pass.
        float t = tMax * pow(float(i) / float(STEPS), 1.4);
        vec2 uv = s0 + d * t;
        float ray = -mix(z0, z1, t) / mix(k0, k1, t);
        float raw = texture2D(depthtex1, onScreen(uv)).r;
        float scene = linearDepth(raw);
        // The hand (merged into the depth for composites) is not in the world to be reflected.
        if (ray > scene && raw < 1.0 && scene > 1.5) {
            float thickness = (ray - previousRay) * 2.0 + 1.0 + scene * 0.2;
            if (ray - scene >= thickness) {
                passedBehind = true;
            } else {
                // Halve the last step a few times to find where the ray crossed the surface.
                float a = previousT;
                float b = t;
                for (int j = 0; j < 5; j++) {
                    float m = 0.5 * (a + b);
                    vec2 q = onScreen(s0 + d * m);
                    if (-mix(z0, z1, m) / mix(k0, k1, m) > linearDepth(texture2D(depthtex1, q).r)) {
                        b = m;
                    } else {
                        a = m;
                    }
                }
                uv = s0 + d * b;
                vec3 seen = texture2D(colortex0, onScreen(uv)).rgb;
                float shown = edgeFade(uv, seen);
                // Near the edge the colour is read from a little up or down, differently on each pixel and frame
                // (and averaged over frames by the upscaler), so where the fade ends there is no clean line.
                vec2 e = pow(abs(uv - 0.5) / REFLECTION_REACH, vec2(8.0));
                float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy + 5.588238 * float(frameCounter % 64),
                    vec2(0.06711056, 0.00583715))));
                vec2 read = onScreen(uv + vec2(0.0, (noise - 0.5) * 0.05 * (e.x + e.y)));
                float hitRaw = texture2D(depthtex1, read).r;
                hitDistance = length(viewPosition(read, hitRaw) - viewPos);
                // Glass or water drawn over the hit, nearer the camera than the reflecting surface, is not on the
                // reflected ray (it lies between the camera and the hit, not between the surface and the hit): read
                // the picture from before they were drawn, or a pane by the camera would show in far water.
                float front = linearDepth(texture2D(depthtex0, read).r);
                bool coveredNear = front < linearDepth(hitRaw) - 0.25 && front < -viewPos.z - 0.25;
                seen = coveredNear ? texture2D(colortex5, read).rgb : texture2D(colortex0, read).rgb;
                // A ray that meets a surface from behind (the underside of a ledge at eye height, whose top is what
                // the screen shows) sees a side that is not on screen and lies in its own shade: darken it rather than
                // show the lit side. Where water lies over the hit, colortex1 holds the water's normal instead.
                bool underWater = !coveredNear && floor(texture2D(colortex2, read).r * 255.0 + 0.5) == float(MAT_WATER);
                if (!underWater && dot(decodeNormal(texture2D(colortex1, read).rg), dir) > 0.1) {
                    seen *= 0.15;
                    unsure = true;
                }
                // Something well in front of the reflecting surface is not what it reflects: the screen shows its
                // near side, the reflection would see another.
                float inFront = clamp(linearDepth(texture2D(depthtex1, onScreen(uv)).r) + viewPos.z + 3.0, 0.0, 1.0);
                shown *= inFront;
                unsure = unsure || inFront < 1.0 || passedBehind;
                return vec4(seen, shown);
            }
        }
        previousT = t;
        previousRay = ray;
        lastUv = uv;
        // Still behind something near the reflecting surface when the ray runs out: an overhang, a bridge, a cave
        // roof over the water, whose underside the screen cannot show.
        hidden = ray > scene + 1.0 && raw < 1.0 && scene > 1.5 && abs(scene + viewPos.z) < 16.0;
    }
    if (hidden) {
        // The ray ends under cover, not in the open sky: show the cover's shaded underside, dimly, instead of the
        // bright sky the caller would otherwise lay there.
        vec3 cover = texture2D(colortex0, onScreen(lastUv)).rgb * 0.15;
        unsure = true;
        return vec4(cover, edgeFade(lastUv, cover) * 0.85);
    }
    unsure = passedBehind;
    return vec4(0.0);
}

#include "/lib/worldtrace.glsl"

// One reflection laid over another, as premultiplied cover: front over back.
vec4 overReflection(vec4 front, vec4 back) {
    float shown = front.a + back.a * (1.0 - front.a);
    return shown > 0.0 ? vec4((front.rgb * front.a + back.rgb * back.a * (1.0 - front.a)) / shown, shown) : vec4(0.0);
}

// What a reflected ray meets, as the Reflections option chooses: on screen, in the copy of the world, or both. With
// both, the copy says where the ray truly meets a block, and the screen is trusted only as far as it agrees: the
// screen cannot see behind what it shows, so a ray that slips under a pier is taken by it for a hit on whatever
// shows beyond the pier on the screen (the blocks standing on it, its lit top). Where the copy meets a block clearly
// nearer than the screen's hit, or about as near where the screen was unsure of its hit (see screenReflection), the
// copy is in front. Where they meet the same place, the screen's own picture is used, lit exactly as the scene is,
// and the copy fills the share it cannot show (a miss, or a hit fading at the screen's edge); a screen hit nearer
// than any block of the copy (a mob, the player) stays. Alpha 0 where nothing is met: the caller shows the sky there.
vec4 reflectionHit(vec3 viewPos, vec3 dir) {
    float hitDistance;
    bool unsure;
#if defined WORLD_REFLECTIONS && REFLECTIONS == 2
    return worldReflection(viewPos, dir);
#elif defined WORLD_REFLECTIONS
    vec4 screen = screenReflection(viewPos, dir, hitDistance, unsure);
    vec4 world = worldReflection(viewPos, dir);
    float lead = hitDistance - worldReflectionDistance;
    if (world.a > 0.0 && (screen.a <= 0.0 || lead > 0.75 || (unsure && lead > -1.0))) {
        return overReflection(world, screen);
    }
    return overReflection(screen, world);
#else
    return screenReflection(viewPos, dir, hitDistance, unsure);
#endif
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
    vec2 entry = causticEntry(ground, mat3(gbufferModelViewInverse) * normalize(shadowLightPosition), ground.y + below);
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
    // The same air as the haze (lib/fog.glsl): thicker low down and in hot, dusty places, clearer in the cold. Rain
    // thickens it while its clouds take most of the sunlight away (directLight).
    float density = isEyeInWater == 1 ? 0.04 : 0.002 * (1.0 + 1.5 * duskAmount()) * (1.0 - 0.4 * rainStrength)
        * (1.0 + 0.4 * agHot - 0.3 * agCold);
#if !defined NETHER && !defined END
    density *= isEyeInWater == 1 ? 1.0 : hazeHeightShare(mat3(gbufferModelViewInverse) * dir * distance);
#endif
    vec3 tint = isEyeInWater == 1 ? vec3(0.2, 0.6, 0.7) * agWaterTint : vec3(1.0);
    // None from a light right on the horizon: the shadow map then turns each ridge's shadow into a flat sheet
    // through the air, and the lit air above it shows as a hard line across the land.
    float lightUp = dot(normalize(shadowLightPosition), normalize(upPosition));
    float fromHorizon = isEyeInWater == 1 ? 1.0 : smoothstep(0.0, 0.06, lightUp);
    return directLight() * tint * lit * phase * 0.5 * (1.0 - exp(-distance * density)) * agFogDensity * agAirMix.x
        * fromHorizon;
}
#endif

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    float depth0 = texture2D(depthtex0, texcoord).r;
    float depth1 = texture2D(depthtex1, texcoord).r;
    float material = floor(texture2D(colortex2, texcoord).r * 255.0 + 0.5);
    bool water = material == float(MAT_WATER) && depth0 < depth1 + 0.00001;
#if REFLECTIONS > 0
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
            vec4 hit = reflectionHit(viewPos, r);
            float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, n), 0.0), 5.0);
            float shown = fresnel * (wetAmount(data.a) * 0.3 + puddle * 0.7);
            // deferred1 laid the haze over the puddle's sky; it lies over what replaces it too.
            color += (hit.rgb - skyColor(r) * agSkyStrength - sunSeen(r)) * hit.a * shown * (1.0 - fogAmount(viewPos));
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
        // The ground under the water, as gbuffers_water found it: how far the view travels through the water, and how
        // deep it is straight down.
        vec3 groundBelow = viewPosition(texcoord, depth1);
        float waterDepth = max((gbufferModelViewInverse * vec4(viewPos - groundBelow, 0.0)).y, 0.0);
        if (dot(n, up) > 0.5) {
            vec3 worldPos = (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + cameraPosition;
            vec2 ripple = rippleSlope(worldPos, length(viewPos));
            slope = waterSlope(worldPos, length(viewPos), surface.gb * 2.0 - 1.0, waveRoom(waterDepth));
            vec2 swell = crestSlope(worldPos, length(viewPos), surface.gb * 2.0 - 1.0, waveRoom(waterDepth));
            n = mat3(gbufferModelView) * reflectionNormal(slope, ripple + swell * 0.9, length(viewPos));
            slope += ripple;
        }
        vec2 bent = texcoord;
#ifdef WATER_REFRACTION
        // What shows through is shifted by the waves alone (flat water shifts nothing), by as much as light bends
        // through the water between the surface and the ground, seen from this far away. gbuffers_water blended
        // the straight view in at 1 - alpha; the bent one takes its place. A bent read that lands on something in
        // front of the water would pull that into it: the straight one stays there.
        vec3 tilt = mat3(gbufferModelView) * vec3(slope.x, 0.0, slope.y);
        float thickness = clamp(length(viewPosition(texcoord, depth1)) - length(viewPos), 0.0, 4.0);
        vec2 shift = vec2(tilt.x * gbufferProjection[0][0], tilt.y * gbufferProjection[1][1])
            * thickness * 0.125 / max(-viewPos.z, 0.5);
        bent = clamp(texcoord + shift, 0.0, 1.0);
        if (texture2D(depthtex1, bent).r < depth0) {
            bent = texcoord;
        }
        color += (texture2D(colortex5, bent).rgb - texture2D(colortex5, texcoord).rgb) * (1.0 - surface.a);
#endif
        // Water takes red out of the light first, then green, as it does seen from inside: what shows through it
        // turns blue-green the further the light travels in it. gbuffers_water blended it in with one alpha for all
        // three colours; the hue is turned here, keeping its brightness.
        float path = clamp(length(groundBelow) - length(viewPos), 0.0, min(waterDepth * 3.0 + 0.5, 24.0));
        vec3 kept = exp(-path * vec3(0.07, 0.022, 0.018) * agWaterMood.x);
        kept = min(kept / max(dot(kept, vec3(0.2126, 0.7152, 0.0722)), 0.001), vec3(1.6));
        color += texture2D(colortex5, bent).rgb * (1.0 - surface.a) * (kept - 1.0);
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
#if REFLECTIONS > 0
        // gbuffers_water already shows the sky in the water: where the ray finds the scene, swap the one for the
        // other, by the same amount.
        vec3 v = normalize(viewPos);
        vec3 r = reflect(v, n);
        vec4 hit = reflectionHit(viewPos, r);
        // gbuffers_water laid the haze over the sky it drew; it lies over what replaces it too, so far lakes do not
        // stand out of the haze as clear mirrors.
        color += (hit.rgb - reflectedSky(r, data.a)) * hit.a * waterFresnel(v, n) * (1.0 - fogAmount(viewPos));
#endif
    }
#if CLOUDS == 2
    // Water and glass are drawn after deferred1 laid the clouds over the land: where they lie farther than the cloud
    // layer (an ocean seen from above the clouds), the clouds go over them here.
    if (isEyeInWater == 0 && depth0 < depth1) {
        vec3 translucentPos = viewPosition(texcoord, depth0);
        vec4 clouds = cloudsTo(normalize(translucentPos), length(translucentPos));
        color = color * (1.0 - clouds.a) + clouds.rgb;
    }
#endif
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
        // Deeper than the sky light can tell (it is gone fifteen blocks down), the water keeps darkening toward the
        // deep sea floor.
        haze *= exp(-max(waterSurfaceGuess() - cameraPosition.y - 12.0, 0.0) * 0.035);
        if (water) {
            // The surface from below: its window onto the world above, and the mirror around it.
            vec3 up = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
            if (abs(dot(decodeNormal(texture2D(colortex1, texcoord).rg), up)) > 0.5) {
                vec3 worldPos = (gbufferModelViewInverse * vec4(seen, 1.0)).xyz + cameraPosition;
                vec2 slope = waterSlope(worldPos, d, texture2D(colortex2, texcoord).gb * 2.0 - 1.0, 1.0);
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
