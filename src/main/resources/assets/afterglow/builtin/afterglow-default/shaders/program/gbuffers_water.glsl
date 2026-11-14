// Water shows the clouds with one read each (cloudsInReflection): the march is left out of this program.
#define CLOUDS_NO_MARCH
#define SIMPLE_SHADOW
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/view.glsl"
uniform sampler2D gtexture;
// Depth without translucent geometry: where the ground under the water is.
uniform sampler2D depthtex1;
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"
#include "/lib/water.glsl"
#include "/lib/reflect.glsl"
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 viewPos;
varying vec3 worldPos;
varying vec3 worldNormal;
varying float isWater;
varying float isGlass;
varying vec3 waterDirect;
varying vec3 waterSkyAmb;
varying vec3 waterCloudBase;

// The deep colour of water: what it scatters back once it is too thick to see through. Linear light.
const vec3 DEEP_WATER = vec3(0.004, 0.028, 0.045);

// Foam texels: sixteen to a block, the size of the game's texture pixels.
const float FOAM_TEXELS = 16.0;

// A hard edge for crisp foam (worked out per foam texel). Otherwise soft for smooth foam, and for pixelated foam too
// small to draw in texels a sharp edge that still blends across a pixel or so, so it neither blurs nor shimmers.
float foamStep(float edge0, float edge1, float x, float crisp) {
    float middle = (edge0 + edge1) * 0.5;
    float spread = (edge1 - edge0) * 0.5 * mix(1.0, 0.15, agWaterFoam.y) * (1.0 - crisp);
    return spread <= 0.0 ? step(middle, x) : smoothstep(middle - spread, middle + spread, x);
}

// The value a quantity that varies smoothly over the surface (the water's depth) takes offset blocks away on it,
// carried there along its gradient: worked out from how it (dv) and the surface position (dx, dy) change between
// neighbouring pixels. Where the ground under the water steps (the gradient is huge) it is held back.
float carriedBy(float value, vec2 dx, vec2 dy, vec2 dv, vec2 offset) {
    float det = dx.x * dy.y - dx.y * dy.x;
    if (abs(det) < 1e-9) {
        return value;
    }
    vec2 gradient = vec2(dv.x * dy.y - dv.y * dx.y, dx.x * dv.y - dy.x * dv.x) / det;
    float steep = length(gradient);
    gradient *= min(steep, 3.0) / max(steep, 1e-6);
    return value + dot(gradient, offset);
}

#if !(defined COLORED_LIGHTING && defined BLOCK_LIGHT_READER)
// How far across the surface (blocks, up to 1.5) the nearest block standing in the water is from the point at on its
// top. The game's water stands most of a block deep right up to the side of a block, so its depth cannot tell where
// the shore is; this looks around instead: a little under the surface, in eight directions at four distances, a point
// the solid scene hides from the eye just in front of it is inside a block. Sees only what is on screen.
float shoreReach(vec3 at) {
    float nearest = 1.5;
    vec3 baseView = (gbufferModelView * vec4(at - vec3(0.0, 0.15, 0.0) - cameraPosition, 1.0)).xyz;
    vec4 baseClip = gbufferProjection * vec4(baseView, 1.0);
    vec3 viewX = gbufferModelView[0].xyz;
    vec3 viewZ = gbufferModelView[2].xyz;
    vec4 projX = gbufferProjection * vec4(viewX, 0.0);
    vec4 projZ = gbufferProjection * vec4(viewZ, 0.0);
    int dirs = -baseView.z > 28.0 ? 4 : 8;
    float da = 6.2831853 / float(dirs);
    int steps = -baseView.z > 28.0 ? 3 : 4;
    for (int i = 0; i < dirs; i++) {
        float a = float(i) * da;
        vec2 dir = vec2(cos(a), sin(a));
        vec3 dirView = dir.x * viewX + dir.y * viewZ;
        vec4 dirClip = dir.x * projX + dir.y * projZ;
        for (int j = 0; j < steps; j++) {
            // 0.15, 0.41, 0.75 and 1.17 blocks out.
            float r = 0.15 + 0.22 * float(j) + 0.04 * float(j * j);
            if (r >= nearest) {
                break;
            }
            vec3 probe = baseView + dirView * r;
            vec4 clip = baseClip + dirClip * r;
            vec2 uv = clip.xy / clip.w * 0.5 + 0.5;
            if (clip.w <= 0.0 || uv != clamp(uv, 0.0, 1.0)) {
                break;
            }
            float sceneZ = -linearDepth(texture2D(depthtex1, uv).r);
            // How far in front of the point the scene is: a little means a block's side stands there; a lot,
            // something nearer the eye that only covers it.
            float gap = length(probe) * (1.0 - sceneZ / probe.z);
            if (gap > 0.02 && gap < 3.0) {
                nearest = r;
                break;
            }
        }
    }
    return nearest;
}
#endif

// How far from the shore the blocks show water to be when they find none.
const float SHORE_FAR = 2.0;

// How far the shore's foam reaches, as a share of the widest: the Foam Width option, on the sea's beaches; a lake,
// river or pond (agWaterFoam.w near 0) carries only a thin rim of it.
float foamWidth() {
    return agWaterFoam.z * mix(0.36, 1.0, agWaterFoam.w);
}

#if defined COLORED_LIGHTING && defined BLOCK_LIGHT_READER
// How far (blocks, up to 2) the point at on the water's top is from the nearest solid block, read from the copy of
// the blocks the mod keeps for coloured light (lib/blocklight.glsl): exact, the same from frame to frame however the
// view shifts, and it sees shores off the screen too. Depth beneath the surface is covered by depthtex1. Below 0 where
// the blocks there are not known (outside the window, or not written yet).
float blockShore(vec3 at) {
    float maxReach = min(SHORE_FAR, foamWidth() * 1.57);
    if (maxReach <= 0.0) {
        return SHORE_FAR;
    }
    // The layer of cells the surface lies in: a still water's top stands 0.89 above its cell's floor. Thin running
    // water may sit lower than 0.15 and be taken for the cell under it, but it is too shallow there to show.
    int layer = int(floor(at.y - 0.15));
    ivec2 centre = ivec2(floor(at.xz));
    vec2 f = at.xz - vec2(centre);
    int dxMin = max(-2, int(floor(f.x - maxReach)));
    int dxMax = min(2, int(floor(f.x + maxReach)));
    int dzMin = max(-2, int(floor(f.y - maxReach)));
    int dzMax = min(2, int(floor(f.y + maxReach)));
    ivec3 minC = ivec3(centre.x + dxMin, layer, centre.y + dzMin);
    ivec3 maxC = ivec3(centre.x + dxMax, layer, centre.y + dzMax);
    ivec3 start = windowStart(cameraPositionInt);
    if (!inWindow(minC, start) || !inWindow(maxC, start)) {
        return -1.0;
    }
    ivec3 sMin = minC >> 4;
    ivec3 sMax = maxC >> 4;
    if (sMin == sMax) {
        if (texelFetch(sections_sampler, positiveMod(sMin, LIGHT_SIZE / 16), 0).r != blockStamp(sMin)) {
            return -1.0;
        }
    } else {
        for (int sz = sMin.z; sz <= sMax.z; sz++) {
            for (int sx = sMin.x; sx <= sMax.x; sx++) {
                ivec3 sec = ivec3(sx, sMin.y, sz);
                if (texelFetch(sections_sampler, positiveMod(sec, LIGHT_SIZE / 16), 0).r != blockStamp(sec)) {
                    return -1.0;
                }
            }
        }
    }
    ivec3 baseTex = texelOf(ivec3(centre.x, layer, centre.y));
    float maxReach2 = maxReach * maxReach;
    float nearest2 = maxReach2;
    for (int dz = dzMin; dz <= dzMax; dz++) {
        float az = max(max(float(dz) - f.y, f.y - float(dz) - 1.0), 0.0);
        float rowBase = az * az;
        if (rowBase >= nearest2) {
            continue;
        }
        int tz = baseTex.z + dz;
        if (tz < 0) {
            tz += LIGHT_SIZE.z;
        } else if (tz >= LIGHT_SIZE.z) {
            tz -= LIGHT_SIZE.z;
        }
        for (int dx = dxMin; dx <= dxMax; dx++) {
            if (dx == 0 && dz == 0) {
                continue;
            }
            float ax = max(max(float(dx) - f.x, f.x - float(dx) - 1.0), 0.0);
            float d2 = ax * ax + rowBase;
            if (d2 < nearest2) {
                int tx = baseTex.x + dx;
                if (tx < 0) {
                    tx += LIGHT_SIZE.x;
                } else if (tx >= LIGHT_SIZE.x) {
                    tx -= LIGHT_SIZE.x;
                }
                if (standsSolid(texelFetch(blocks_sampler, ivec3(tx, baseTex.y, tz), 0).r)) {
                    nearest2 = d2;
                }
            }
        }
    }
    return nearest2 >= maxReach2 ? SHORE_FAR : sqrt(nearest2);
}
#endif

// How far from the shore the point at on the water's top is, for the foam (blocks, up to far: SHORE_FAR from the
// blocks, 1.5 from the screen): from the blocks where they are known (known), so it holds still; otherwise by looking
// around on the screen. Not looked for at all unless look.
float shoreDistance(vec3 at, bool look, out bool known, out float far) {
    known = false;
    far = 1.5;
    if (!look) {
        return far;
    }
#if defined COLORED_LIGHTING && defined BLOCK_LIGHT_READER
    float fromBlocks = blockShore(at);
    known = fromBlocks >= 0.0;
    far = SHORE_FAR;
    return known ? fromBlocks : far;
#else
    return shoreReach(at);
#endif
}

// The foam on the water's top at xz, where it is vertical blocks deep and runs along flow; far is how deep it looks
// where no shore was found, cap is how far up a crest it is (0 with no crests), caps how many white caps the water
// there may carry (0 to 1).
float topFoam(vec2 xz, float vertical, float far, vec2 flow, float cap, float caps, float crisp) {
    float scale = foamWidth();
    float flowSq = dot(flow, flow);
    float top = 0.76 - 0.12 * rainStrength - 0.05 * (agWaterMix.z - 1.0);
    bool nearShore = vertical < far && vertical < scale * 1.57;
    bool hasRush = flowSq > 0.0225;
    bool hasCaps = caps > 0.0 && min(agWaterMix.z, 1.0) > 0.0 && cap > top - 0.09;
    if (!nearShore && !hasRush && !hasCaps) {
        return 0.0;
    }
    float t = frameTimeCounter;
    // Each foam texel's own share of chance, so crisp foam frays into single texels at its edges; soft foam fades.
    float fray = mix(0.5, waveHash(floor(xz * FOAM_TEXELS)), crisp);
    float shoreFoam = 0.0;
    if (nearShore) {
        // A band along the shore, its outer edge wandering with a slow swell: solid by the shore, broken further out.
        float width = (0.45 + 0.35 * waveValue(xz * 0.9 + vec2(0.13, -0.11) * t)) * scale;
        float reach = width * (0.65 + 0.7 * fray);
        float edge = 1.0 - foamStep(reach - width * 0.6, reach + width * 0.6, vertical, crisp);
        // Lines of foam washing in toward the shore: crests of a wave whose phase runs with the water's depth, so they
        // move to where it thins, broken up along their length by noise. Mostly on the sea, where waves roll in.
        float lines = 0.0;
        if (vertical < 1.4 * scale) {
            float wash = fract(vertical * 1.6 / max(scale, 0.2) + t * 0.3 + waveValue(xz * 0.35) * 0.6);
            lines = foamStep(0.82, 0.9, wash, crisp) * (1.0 - foamStep(0.92, 0.98, wash, crisp))
                * foamStep(0.35, 0.6, waveValue(xz * 0.8 + t * 0.1) + (fray - 0.5) * 0.3, crisp)
                * (1.0 - smoothstep(0.3 * scale, 1.4 * scale, vertical)) * mix(0.3, 1.0, agWaterFoam.w);
        }
        // The widest foam would reach past where the shore is looked for: it thins out before then, never left lying over
        // all the open water.
        shoreFoam = max(edge, lines * 0.8) * (1.0 - smoothstep(far * 0.8, far, vertical));
    }
    // Fast water breaks white: streaks of foam carried along with the flow where it runs down a slope, more of them
    // the faster it runs.
    float rush = 0.0;
    if (hasRush) {
        float speed = sqrt(flowSq);
        rush = smoothstep(0.15, 0.6, speed)
            * foamStep(0.38, 0.52, waveValue((xz - flow * t * 2.5) * 1.6) + speed * 0.25 + (fray - 0.5) * 0.2, crisp);
    }
    // White caps where the crests stand highest (only in the tallest of a set), broken up. Rain and higher waves
    // (agWaterMix.z) break more of them.
    float whiteCaps = 0.0;
    if (hasCaps) {
        whiteCaps = foamStep(top - 0.03, top + 0.03, cap + (waveValue(xz * 2.3 + t * 0.4) - 0.5) * 0.12
            + (fray - 0.5) * 0.06, crisp) * caps * min(agWaterMix.z, 1.0);
    }
    return max(shoreFoam, max(rush * 0.9, whiteCaps * 0.85));
}

// The foam on a falling sheet of water (the sides of a waterfall): sheet is across its face and up it, in blocks.
// Most of a falling sheet is white water, long strands of it pouring down, with the water itself glimpsed between.
float fallFoam(vec2 sheet, bool crisp) {
    float pour = waveValue(vec2(sheet.x * 3.0, (sheet.y + frameTimeCounter * 4.0) * 0.45));
    float strands = waveValue(vec2(sheet.x * 7.0, sheet.y * 0.2));
    return mix(0.35, 1.0, foamStep(0.36, 0.48, pour * 0.7 + strands * 0.3, crisp ? 1.0 : 0.0));
}

// A point snapped to the middle of its foam texel.
vec2 foamTexel(vec2 p) {
    return (floor(p * FOAM_TEXELS) + 0.5) / FOAM_TEXELS;
}

// How crisp foam may be at a pixel that spans footprint blocks of the surface (its fwidth): fully while one foam
// texel spans more than a pixel or so, none once several share a pixel (far off, or seen at a slant), where squares
// would only shimmer.
float foamCrispness(float footprint) {
    return agWaterFoam.y * (1.0 - smoothstep(0.55, 1.1, footprint * FOAM_TEXELS));
}

/* DRAWBUFFERS:012 */
void main() {
    vec2 light = lightLevels(lmcoord);
    float distance = length(viewPos);
    vec3 n = normalize(worldNormal);
    bool water = isWater > 0.5;
    // Only the top of the water waves; the sides keep their face normal.
    vec2 slope = vec2(0.0);
    vec2 ripple = vec2(0.0);
    vec2 flow = vec2(0.0);
    bool top = water && abs(n.y) > 0.5;
    // The ground under the water, from the depth without translucent geometry: how far the view ray travels through
    // the water to it, and how deep the water is straight down from the top.
    vec2 screen = gl_FragCoord.xy / vec2(viewWidth, viewHeight);
    vec3 groundView = viewPos * (-linearDepth(texture2D(depthtex1, screen).r) / min(viewPos.z, -1e-4));
    float pathThrough = max(length(groundView) - distance, 0.0);
    float groundY = dot(vec3(gbufferModelViewInverse[0].y, gbufferModelViewInverse[1].y, gbufferModelViewInverse[2].y), groundView)
        + gbufferModelViewInverse[3].y + cameraPosition.y;
    float depth = max(worldPos.y - groundY, 0.0);
    // How near the shore the foam counts the water: the shallower of its depth and the way the view travels through
    // it. Most shores in the game are the upright side of a block, where the water stays deep right up to it but the
    // view meets the block just under the surface.
    float shore = min(depth, pathThrough);
    // How the surface and the shore change between neighbouring pixels, for the foam: taken here, before any branch.
    vec3 worldSpan = fwidth(worldPos);
    vec2 xzDx = dFdx(worldPos.xz);
    vec2 xzDy = dFdy(worldPos.xz);
    vec2 shoreDxy = vec2(dFdx(shore), dFdy(shore));
    vec2 swell = vec2(0.0);
    float crest = 0.0;
    if (top) {
        flow = waterFlow(n);
        waterWaves(worldPos, distance, flow, waveRoom(depth), slope, swell, crest);
        ripple = rippleSlope(worldPos, distance);
        n = waterNormal(slope + ripple) * sign(n.y);
    }
    vec3 viewNormal = mat3(gbufferModelView) * n;
    vec3 flatNormal = mat3(gbufferModelView) * normalize(worldNormal);
    // A face seen from behind is turned to face the camera.
    bool away = dot(flatNormal, viewPos) > 0.0;
    if (away) {
        viewNormal = -viewNormal;
        flatNormal = -flatNormal;
    }
    // Seen from below (from inside the water): a face seen from behind, or the copy of the top the game draws facing
    // down, which only shows from beneath. It shows no sky reflection and is not deep.
    bool below = away || normalize(worldNormal).y < -0.5;
    vec3 direct = waterDirect;
    vec3 skyAmb = waterSkyAmb;
    if (!water) {
        vec4 albedo = texture2D(gtexture, texcoord) * tint;
        albedo.rgb = pow(albedo.rgb, vec3(2.2));
        vec3 glassShadow = vec3(0.0);
        bool glassSun = isGlass > 0.5 && !below && light.y > 0.05 && dot(direct, vec3(1.0)) > 0.0;
        if (glassSun) {
            glassShadow = shadowAt(viewPos, viewNormal, light.y);
        }
        vec3 color = shadeWithPrecomputed(albedo.rgb, viewPos, viewNormal, light, 0.0, 0.0, glassSun, glassShadow, direct, skyAmb);
        float alpha = albedo.a;
        if (isGlass > 0.5 && !below) {
            // Glass and ice are smooth: they reflect the sky and catch the sun, as water does.
            vec3 v = normalize(viewPos);
            float fresnel = 0.04 + 0.96 * pow(1.0 - max(dot(-v, viewNormal), 0.0), 5.0);
            vec3 sky = skyColor(reflect(v, viewNormal)) * agSkyStrength * smoothstep(0.0, 0.6, light.y);
            vec3 glint = direct * sunGlint(viewNormal, -v, normalize(shadowLightPosition), 0.2)
                * glassShadow * smoothstep(0.3, 0.8, light.y);
            float newAlpha = mix(alpha, 1.0, fresnel);
            color = (mix(color * alpha, sky, fresnel) + glint) / max(newAlpha, 0.001);
            alpha = newAlpha;
        }
        gl_FragData[0] = vec4(applyFog(color, viewPos, light.y), alpha);
        gl_FragData[1] = vec4(encodeNormal(viewNormal), light);
        gl_FragData[2] = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    // How far the view ray travels through the water before it meets the ground: thin water is clear, deep water
    // shows only its own colour. On the top, no more than a few times the depth: a shallow beach seen at a slant is
    // still a shallow beach. vertical is how deep it is, for its colour and its foam.
    float thickness = below ? 0.0 : (top ? min(pathThrough, depth * 3.0 + 0.5) : pathThrough);
    float vertical = below ? 0.0 : (top ? depth : pathThrough);
    // Clearer water (agWaterStyle.y) lets more through and closes up further down; the water of the biome the camera
    // is in (agWaterMood.x) is clearer or murkier, as it is under water.
    float murk = mix(1.0, agWaterMood.x, 0.6);
    float opacity = mix(0.12 / agWaterStyle.y, 1.0, 1.0 - exp(-thickness * 0.32 * murk / agWaterStyle.y));

    // Its colour by surface style. Pillow: the game's texture showing faintly through the deep colour. Glass: the
    // deep colour lightly, with the texture's bright streaks drawn on the surface below. Vivid: no texture, turquoise
    // where it is shallow and the deep colour where it is deep, both of the biome's water colour.
    vec3 hue = pow(tint.rgb, vec3(2.2));
    float streaks = 0.0;
    vec3 body;
    if (agWaterLook.x < 0.5) {
        vec4 albedo = texture2D(gtexture, texcoord) * tint;
        body = mix(pow(albedo.rgb, vec3(2.2)), DEEP_WATER, 1.0 - 0.15 * agWaterStyle.x);
    } else if (agWaterLook.x < 1.5) {
        // A light tint of the biome's own water colour (the game's blue), barely darkened.
        body = mix(DEEP_WATER, hue * 0.09, 0.7);
        float texel = dot(pow(texture2D(gtexture, texcoord).rgb, vec3(2.2)), vec3(0.2126, 0.7152, 0.0722));
        streaks = smoothstep(0.42, 0.8, texel) * agWaterStyle.x * (1.0 - smoothstep(16.0, 64.0, distance));
    } else {
        body = mix(hue * vec3(0.05, 0.16, 0.17), DEEP_WATER, 1.0 - exp(-vertical * 0.3 * murk));
    }
    // Tinted by the biome's water as well: turquoise in warm seas, deep blue in cold ones, green-brown in a swamp.
    body *= agWaterTint * mix(vec3(1.0), agWaterColor, 0.6);
    float alpha = below ? 0.55 : opacity;
    if (!below && streaks > 0.0) {
        // Glass: the texture's light streaks, pale and of the water's colour, lie on the surface.
        body = mix(body, mix(hue, vec3(1.0), 0.6) * 0.6 * agWaterTint, streaks * 0.35);
        alpha = max(alpha, streaks * 0.35);
    }
    vec3 color = vec3(0.0);
    vec3 v = viewPos / max(distance, 1e-6);
    vec3 calm = top && !below ? mat3(gbufferModelView) * reflectionNormal(slope, ripple + swell * 0.9, distance)
        : viewNormal;
    if (!below) {
        bool hasSun = light.y > 0.05 && dot(direct, vec3(1.0)) > 0.0;
        vec3 sunShadow = hasSun ? shadowAt(viewPos, viewNormal, light.y) : vec3(0.0);
        color = shadeWithPrecomputed(body, viewPos, viewNormal, light, 0.0, 0.0, true, sunShadow, direct, skyAmb);
        // White caps need water deep enough to carry the swells, and break most over the shelving water off a beach:
        // far out, over deep water, the sea is a little calmer.
        float room = waveRoom(depth);
        float caps = smoothstep(0.6, 0.95, room) * (1.0 - 0.45 * smoothstep(8.0, 20.0, depth));
        // Foam: on the top along the shore, washing in, over fast water and on the crests; on the sides, pouring down.
        // Pixelated foam (the Foam Style option) is worked out at the middle of each foam texel, so it lies on the
        // water in crisp squares; where the texels grow smaller than a pixel it goes over to soft foam.
        float foam = 0.0;
        if (agWaterLook.y > 0.0) {
            if (top) {
                float crisp = foamCrispness(max(worldSpan.x, worldSpan.z));
                // Far off the shore's foam is too thin to see: no need to look for it.
                bool look = distance < 10.0;
                if (!look || crisp <= 0.05) {
                    crisp = 0.0;
                }
                if (crisp > 0.0) {
                    vec2 texel = foamTexel(worldPos.xz);
                    // A foam texel from the blocks holds the same from frame to frame. The screen's depth and look round
                    // are only a stand-in where the blocks are not known: they shift with the view's jitter and can turn
                    // a whole texel on and off.
                    bool known;
                    float far;
                    float texelDepth = shoreDistance(vec3(texel.x, worldPos.y, texel.y), true, known, far);
                    if (!known) {
                        texelDepth = min(texelDepth, carriedBy(shore, xzDx, xzDy, shoreDxy, texel - worldPos.xz));
                    }
                    vec2 foamPos = crisp >= 1.0 ? texel : mix(worldPos.xz, texel, crisp);
                    float foamDepth = crisp >= 1.0 ? min(depth, texelDepth) : mix(min(known ? depth : shore, texelDepth), min(depth, texelDepth), crisp);
                    foam = topFoam(foamPos, foamDepth, far, flow, crest, caps, crisp);
                } else {
                    bool known;
                    float far;
                    float reach = shoreDistance(worldPos, look, known, far);
                    foam = topFoam(worldPos.xz, min(known ? depth : shore, reach), far, flow, crest, caps, 0.0);
                }
                foam *= smoothstep(0.5, 0.9, abs(n.y));
            } else {
                vec2 face = normalize(worldNormal.xz + vec2(0.0001, 0.0));
                vec2 sheet = vec2(dot(worldPos.xz, vec2(-face.y, face.x)), worldPos.y);
                float crisp = foamCrispness(max(max(worldSpan.x, worldSpan.z), worldSpan.y));
                if (crisp < 1.0) {
                    foam = fallFoam(sheet, false);
                }
                if (crisp > 0.0) {
                    foam = mix(foam, fallFoam(foamTexel(sheet), true), crisp);
                }
            }
            // Foam thins as the view flattens along the surface, where it would shimmer and bury the water, and far off,
            // where only a pale trace of it is left.
            float facingView = abs(dot(v, flatNormal));
            foam *= mix(0.45, 1.0, smoothstep(0.03, 0.35, facingView))
                * (1.0 - 0.55 * smoothstep(24.0, 64.0, distance) - 0.45 * smoothstep(64.0, 128.0, distance))
                * agWaterLook.y;
            if (foam > 0.0) {
                vec3 foamColor = shadeWithPrecomputed(vec3(0.8), viewPos, mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0),
                    light, 0.0, 0.0, true, sunShadow, direct, skyAmb);
                color = mix(color, foamColor, min(foam * 0.9, 1.0));
                alpha = max(alpha, min(foam * 0.9, 1.0));
            }
        }

        // In light blended over what is behind: the water's own colour where it is not reflecting, the sky (with
        // its clouds) where it is, and the sun's glint. What is reflected is not seen through, so the reflection
        // takes its share of the alpha too. composite swaps the scene in for the sky where its rays find it.
        float fresnel = waterFresnel(v, calm);
        vec3 premultiplied = color * alpha * (1.0 - fresnel)
            + reflectedSkyBase(reflect(v, calm), light.y, waterCloudBase) * fresnel;
        alpha = alpha * (1.0 - fresnel) + fresnel;
        // The glint follows the full waves, so the sun's path on the water sparkles. Far off, where the waves have
        // calmed to a mirror, the many small waves too fine to draw still scatter it: a rougher glint there spreads
        // the sun into a wide path of light across the water instead of one thin line.
        vec3 l = normalize(shadowLightPosition);
        vec3 sunOnWater = direct * sunShadow * smoothstep(0.3, 0.8, light.y);
        bool litSun = dot(sunOnWater, vec3(1.0)) > 0.0;
        if (litSun) {
            float glintRoughness = mix(0.18, 0.38, smoothstep(16.0, 160.0, distance));
            premultiplied += sunOnWater * sunGlint(viewNormal, -v, l, glintRoughness) * 0.35;
        }
        // Light through the waves: looking across the water toward a low sun, the sides of the waves facing the eye
        // are thin enough near their crests for its light to pass through, and glow green-blue.
        if (top) {
            vec3 through = vec3(0.12, 0.55, 0.45) * agWaterTint * mix(vec3(1.0), agWaterColor, 0.6);
            vec3 lWorld = mat3(gbufferModelViewInverse) * l;
            if (litSun && distance < 96.0 && lWorld.y < 0.6) {
                vec3 vWorld = mat3(gbufferModelViewInverse) * v;
                vec2 viewFlat = normalize(vWorld.xz + vec2(0.0001, 0.0));
                float dotSun = max(dot(viewFlat, normalize(lWorld.xz + vec2(0.0001, 0.0))), 0.0);
                float against = dotSun * dotSun * dotSun * (1.0 - smoothstep(0.15, 0.6, lWorld.y));
                float facing = clamp(dot(slope, viewFlat) * 5.0, 0.0, 1.0);
                premultiplied += sunOnWater * through * against * facing * 0.18 * (1.0 - fresnel)
                    * (1.0 - smoothstep(24.0, 96.0, distance));
            }
            // Crests catching a low sun: their steep sunward faces turn to meet light that flat water lets glance
            // off, and burn gold along the swells at sunrise and sunset.
            if (crest > 0.15) {
                float c2 = crest * crest;
                if (litSun && lWorld.y < 0.5) {
                    float caught = max(dot(n, lWorld) - max(lWorld.y, 0.0), 0.0);
                    float low = 1.0 - smoothstep(0.1, 0.5, lWorld.y);
                    premultiplied += sunOnWater * (c2 * crest) * caught * low * (0.4 + 0.6 * goldenHour()) * 2.5
                        * (1.0 - fresnel);
                }
                // Light scattered up through the thin water at the tops of the crests, from the sky and the sun:
                // their peaks show paler and greener than the troughs between them, so the swells read from any side.
                if (distance < 128.0) {
                    float l2 = light.y * light.y;
                    vec3 skyAbove = skyAmb * agSkyStrength * smoothstep(0.0, 0.6, light.y) * (0.4 + 0.6 * (l2 * l2 * l2));
                    premultiplied += (skyAbove * 0.6 + sunOnWater * 0.15) * through * (c2 * sqrt(crest)) * 0.5
                        * (1.0 - fresnel) * (1.0 - smoothstep(48.0, 128.0, distance));
                }
            }
        }
        // Glitter: each texel of the surface (sixteen to a block) is a tiny facet tipped its own way, now and then
        // turning to flash the sun at the eye. Seen as a wide fan of twinkling points on the water toward the sun,
        // strongest when the sun is low; too fine to see far off, where the rough glint above stands in for it.
        if (litSun && distance < 72.0 && agTwilight2.y > 0.0) {
            vec2 cell = floor(worldPos.xz * 16.0);
            float seed = fract(sin(dot(cell, vec2(12.9898, 78.233))) * 43758.5453);
            float flash = 0.5 + 0.5 * sin(frameTimeCounter * (1.2 + 2.4 * seed) + seed * 40.0);
            float facet = smoothstep(0.55, 1.0, flash) * step(0.7, fract(seed * 7.13));
            // The Water Glitter option (agTwilight2.y) sets how bright it is.
            premultiplied += sunOnWater * sunGlint(viewNormal, -v, l, 0.42) * facet * 18.0 * (0.35 + 0.65 * goldenHour())
                * agTwilight2.y
                * (1.0 - smoothstep(32.0, 72.0, distance));
        }
        color = premultiplied / alpha;
    } else if (top) {
        // From inside the water, the surface is a window onto the world above only within about 49 degrees of
        // straight up; further out it reflects the water itself back (total internal reflection).
        float window = smoothstep(0.6, 0.72, max(dot(-v, viewNormal), 0.0));
        // In the window the light coming down through the surface is bright and scattered: the world above shows
        // through a pale veil of it (which also keeps the deep blue of the sky from turning violet).
        color = underwaterColor(light.y) * mix(1.0, 3.0, window);
        alpha = mix(1.0, 0.35, window);
    }
    gl_FragData[0] = vec4(applyFog(color, viewPos, light.y), alpha);
    gl_FragData[1] = vec4(encodeNormal(calm), light);
    // The way it runs, so composite works out the same waves, and the alpha it was blended with, for refraction.
    gl_FragData[2] = vec4(float(MAT_WATER) / 255.0, flow * 0.5 + 0.5, alpha);
}
