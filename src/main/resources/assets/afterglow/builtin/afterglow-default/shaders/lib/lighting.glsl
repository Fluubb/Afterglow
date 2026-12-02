#ifndef LIGHTING_GLSL
#define LIGHTING_GLSL
#include "/lib/distort.glsl"
#include "/lib/sky.glsl"
#if defined COLORED_LIGHTING && defined BLOCK_LIGHT_READER
#include "/lib/blocklight.glsl"
#endif
#if defined BLOCK_SHADOWS_ON && defined BLOCK_SHADOW_TRACER
#include "/lib/blockshadows.glsl"
#endif
#if CLOUDS == 4 && !defined NETHER && !defined END
// Cumulus shades the ground in the sun (shadowAt).
#include "/lib/clouds/shadow.glsl"
#define CUMULUS_GROUND_SHADE
#endif
#ifdef SHADOWS
// Everything that casts (shadowtex0), opaque blocks only (shadowtex1), and the colour of the nearest caster.
uniform sampler2D shadowtex0;
uniform sampler2D shadowtex1;
uniform sampler2D shadowcolor0;

// Whether the sun reaches a point in the air (view space): one tap, no bias. 1 outside the shadow map.
float sunVisible(vec3 viewPos) {
    vec4 clip = shadowProjection * (shadowModelView * (gbufferModelViewInverse * vec4(viewPos, 1.0)));
    clip.xy = distortShadow(clip.xy);
    clip.z *= SHADOW_Z_SCALE;
    vec3 p = clip.xyz * 0.5 + 0.5;
    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0) {
        return 1.0;
    }
    return step(p.z - 0.0005, texture2D(shadowtex0, p.xy).r);
}
#endif

// How much sun a surface gets judged from its sky light alone: open sky is lit, a step under cover is not. Used past
// the shadow map's reach and when there is no shadow map at all.
float shadowFromSkyLight(float skyLight) {
    return smoothstep(0.8, 0.97, skyLight);
}

#ifdef SHADOWS
// Where a surface point falls in the shadow map, and the depth bias it needs there. False outside the map.
bool shadowCoord(vec3 viewPos, vec3 normal, out vec3 p, out float bias) {
    // The size of one shadow-map texel on the world here, in blocks: the distortion spends more texels near the
    // player. Offset and bias are measured in it, so the shadow starts right at the foot of its caster up close.
    vec2 undistorted = (shadowProjection * (shadowModelView * (gbufferModelViewInverse * vec4(viewPos, 1.0)))).xy;
    float texelBlocks = 2.0 / (shadowProjection[0][0] * float(shadowMapResolution)) * (length(undistorted) * 0.85 + 0.15);
    vec3 offset = normal * (0.01 + texelBlocks * 1.5);
    vec4 world = gbufferModelViewInverse * vec4(viewPos + offset, 1.0);
    vec4 clip = shadowProjection * (shadowModelView * world);
    clip.xy = distortShadow(clip.xy);
    clip.z *= SHADOW_Z_SCALE;
    p = clip.xyz * 0.5 + 0.5;
    // More bias where the surface is nearly edge-on to the light, against acne stripes: a texel's width there
    // spans more depth. Turned from blocks into map depth by the projection's own depth scale.
    float nl = clamp(dot(normal, normalize(shadowLightPosition)), 0.05, 1.0);
    float slope = min(sqrt(1.0 - nl * nl) / nl, 4.0);
    bias = texelBlocks * (0.5 + slope) * abs(shadowProjection[2][2]) * 0.5 * SHADOW_Z_SCALE;
    return p.x >= 0.0 && p.x <= 1.0 && p.y >= 0.0 && p.y <= 1.0;
}

// The share of the shadow map's taps around p that see the sun, the taps turned by turn (radians).
#if !defined SIMPLE_SHADOW && !defined DEFERRED_HAS_SHADOW
float softShadow(vec3 p, float bias, float turn) {
#if SHADOW_TAPS == 1
    return step(p.z - bias, texture2D(shadowtex0, p.xy).r);
#else
    float texel = 1.0 / float(shadowMapResolution);
    float radius = SHADOW_TAPS >= 8 ? 1.6 : 1.0;
#if SHADOW_TAPS >= 8 && !defined WATER_SOFT_SHADOW
    // Contact hardening: the further the caster is from the surface, the softer the shadow's edge. Look for
    // casters nearby first and size the filter by their distance.
    const mat2 ROT_60 = mat2(0.5, 0.8660254, -0.8660254, 0.5);
    vec2 blockerDir = vec2(cos(turn), sin(turn)) * 5.0 * texel;
    float blockers = 0.0;
    float blockerDepth = 0.0;
    for (int i = 0; i < 6; i++) {
        float d = texture2D(shadowtex0, p.xy + blockerDir).r;
        if (d < p.z - bias) {
            blockers += 1.0;
            blockerDepth += d;
        }
        blockerDir = ROT_60 * blockerDir;
    }
    if (blockers > 0.0) {
        radius = clamp((p.z - blockerDepth / blockers) * 3000.0, 0.8, 6.0);
    }
#endif
#ifdef WATER_SOFT_SHADOW
    const int WATER_TAPS = SHADOW_TAPS < 2 ? SHADOW_TAPS : 2;
#else
    const int WATER_TAPS = SHADOW_TAPS;
#endif
    const mat2 GOLDEN_ROT = mat2(-0.73739372, 0.67546318, -0.67546318, -0.73739372);
    vec2 tapDir = vec2(cos(turn), sin(turn)) * radius * texel;
    float lit = 0.0;
    for (int i = 0; i < WATER_TAPS; i++) {
        float r = sqrt((float(i) + 0.5) / float(WATER_TAPS));
        lit += step(p.z - bias, texture2D(shadowtex0, p.xy + tapDir * r).r);
        tapDir = GOLDEN_ROT * tapDir;
    }
    return lit / float(WATER_TAPS);
#endif
}
#endif
#endif

// The soft shadow already worked out for the surface being shaded, or below 0 when there is none: deferred works
// it out with a pattern that the next pass averages away, and sets this before it calls shade.
float filteredSunlight = -1.0;

// The sunlight reaching a surface past what stands near it (the shadow map, or the sky light beyond it), as a colour:
// black in shadow, white in full sun, and tinted where only stained glass stands in the way.
vec3 shadowAtGround(vec3 viewPos, vec3 normal, float skyLight) {
#ifdef SHADOWS
    float distanceFade = smoothstep(shadowDistance * 0.8, shadowDistance, length(viewPos));
#ifdef DEFERRED_HAS_SHADOW
    float lit = filteredSunlight;
    if (lit >= 0.999) {
        return vec3(mix(lit, shadowFromSkyLight(skyLight), distanceFade));
    }
    vec3 p;
    float bias;
    if (!shadowCoord(viewPos, normal, p, bias)) {
        return vec3(shadowFromSkyLight(skyLight));
    }
#else
    vec3 p;
    float bias;
#ifdef SIMPLE_SHADOW
    if (!shadowCoord(viewPos, normal, p, bias)) {
        return vec3(shadowFromSkyLight(skyLight));
    }
    float lit = step(p.z - bias, texture2D(shadowtex0, p.xy).r);
    return vec3(mix(lit, shadowFromSkyLight(skyLight), distanceFade));
#else
    float lit = filteredSunlight;
    if (lit >= 0.999) {
        return vec3(mix(lit, shadowFromSkyLight(skyLight), distanceFade));
    }
    if (!shadowCoord(viewPos, normal, p, bias)) {
        return vec3(shadowFromSkyLight(skyLight));
    }
    if (lit < 0.0) {
#if SHADOW_TAPS == 1
        lit = step(p.z - bias, texture2D(shadowtex0, p.xy).r);
#else
        // Turned differently on each texel of the block's face (a sixteenth of a block), the same every frame: the
        // soft edge stays put on the world, so it does not crawl while the camera moves. Taken from just inside the
        // surface, so a face on a block boundary does not flicker between the texels on either side.
        vec3 cell = floor(mod((gbufferModelViewInverse * vec4(viewPos - normal * 0.02, 1.0)).xyz + cameraPosition, 64.0) * 16.0);
        vec3 h = fract(cell * vec3(0.1031, 0.1030, 0.0973));
        h += dot(h, h.yxz + 33.33);
        lit = softShadow(p, bias, fract((h.x + h.y) * h.z) * 6.2831853);
#endif
    }
#endif
#endif
#ifndef SIMPLE_SHADOW
    // Translucent casters (stained glass, ice) are in shadowtex0 but not in shadowtex1: where only one of those
    // stands in the way, the light comes through in the colour the shadow pass stored for it (program/shadow.glsl).
    // Entities are not in shadowtex1 either, but they are opaque, which their alpha in shadowcolor0 says.
    vec3 sun = vec3(lit);
    if (lit < 0.999 && p.z - bias > texture2D(shadowtex0, p.xy).r && p.z - bias <= texture2D(shadowtex1, p.xy).r) {
        vec4 glass = texture2D(shadowcolor0, p.xy);
        if (glass.a < 0.9) {
            sun = mix(vec3(1.0), pow(glass.rgb, vec3(2.2)), agGlassTint);
        }
    }
    return mix(sun, vec3(shadowFromSkyLight(skyLight)), distanceFade);
#endif
#else
    return vec3(shadowFromSkyLight(skyLight));
#endif
}

// The sunlight reaching a surface: shadowAtGround, and with Cumulus the shade of the clouds overhead (cloudShadowAt),
// at every distance. Where the ground is in shadow already, or the clouds cast none (exactly 1), it is shadowAtGround.
vec3 shadowAt(vec3 viewPos, vec3 normal, float skyLight) {
    vec3 ground = shadowAtGround(viewPos, normal, skyLight);
#ifdef CUMULUS_GROUND_SHADE
    if (max(ground.r, max(ground.g, ground.b)) > 0.0) {
        ground *= cloudShadowAt((gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + cameraPosition);
    }
#endif
    return ground;
}

// The colour of the sun (by day) or the moon (by night) as it reaches the ground. Black where there is neither.
vec3 directLight() {
#if defined NETHER || defined END
    return vec3(0.0);
#else
    // The sun fades out at the horizon, where the shadows switch to the moon. The moon's light comes in only as the
    // twilight deepens: in the bright sky just after sunset it casts nothing to see (and its beams, low across the
    // land, lit the air above every ridge's shadow as a hard flat sheet). The sun's colour is what the air lets
    // through, so it turns gold and then amber as it sinks.
    float h = sunHeight();
    vec3 sun = vec3(1.0, 0.92, 0.82) * agSunTint * agSunStrength * 3.0 * sunTransmittance(h);
    vec3 moon = vec3(0.12, 0.15, 0.24) * agMoonStrength;
    return (sun * smoothstep(0.0, 0.05, h) + moon * smoothstep(0.04, 0.16, -h)) * (1.0 - rainStrength * 0.85);
#endif
}

// The colour of water lit from above, as seen from inside it: the sky and sun scattered toward the eye, mostly in
// green and blue, tinted by the underwater style and Underwater Colour. skyLight says how far under cover (or how deep)
// the place is.
vec3 underwaterColor(float skyLight) {
    vec3 light = skyColor(normalize(upPosition)) * agSkyStrength * 0.6 + directLight() * 0.06;
    return light * vec3(0.08, 0.42, 0.52) * agWaterTint * agWaterColor * agUnderTint
        * (0.1 + 0.9 * skyLight * skyLight);
}

// GGX highlight of the sun on a smooth surface, with Schlick's Fresnel.
float sunGlint(vec3 n, vec3 v, vec3 l, float roughness) {
    vec3 h = normalize(l + v);
    float nh = max(dot(n, h), 0.0);
    float a2 = roughness * roughness * roughness * roughness;
    float d = nh * nh * (a2 - 1.0) + 1.0;
    float distribution = a2 / (3.14159 * d * d);
    float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(h, v), 0.0), 5.0);
    return distribution * fresnel * max(dot(n, l), 0.0) * 0.25;
}

// How much of the sky, bounce and block light reaches the surface being shaded: deferred sets it from its ambient
// occlusion before it calls shade; everything else leaves it at 1.
float ambientOcclusion = 1.0;

vec3 shadeWithPrecomputed(vec3 albedo, vec3 viewPos, vec3 normal, vec2 light, float sss, float emission,
        bool hasShadow, inout vec3 sunShadow, vec3 direct, vec3 skyAmb) {
    // A light the player holds lights what is around them, losing a level a block as placed light does.
    float held = float(max(heldBlockLightValue, heldBlockLightValue2));
    float placed = light.x;
    float heldLevel = clamp((held - length(viewPos)) / 15.0, 0.0, 1.0);
#if defined BLOCK_SHADOWS_ON && defined BLOCK_SHADOW_TRACER
    // Placed lights near the surface cast sharp shadows: the placed light is cut to what the traced lights still give
    // in a straight line, but never below a quarter as bright (0.59 of the level, as brightness goes with level^2.6:
    // the flowing light brings some round a corner), and only as far as those lights are what lights the place; the
    // held light is never shadowed.
    if (placed > 0.0) {
        float direct;
        float reach;
        float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy + 5.588238 * float(frameCounter % 64),
            vec2(0.06711056, 0.00583715))));
        blockShadow(mat3(gbufferModelViewInverse) * viewPos + gbufferModelViewInverse[3].xyz,
            normalize(mat3(gbufferModelViewInverse) * normal), jitter, direct, reach);
        float shadowed = min(placed, max(direct, 0.59 * placed));
        light.x = mix(placed, shadowed, smoothstep(placed - 0.1, placed, reach));
    }
#endif
    light.x = max(light.x, heldLevel);
    float up = dot(normal, normalize(upPosition)) * 0.5 + 0.5;
    vec3 warm = mix(vec3(1.0, 0.95, 0.85), vec3(1.0, 0.62, 0.30), agBlockWarmth);
#if defined COLORED_LIGHTING && defined BLOCK_LIGHT_READER
    if (light.x > 0.0) {
        warm = blockLightTint(viewPos, normal, warm, placed, heldLevel);
    }
#endif
    vec3 block = warm * pow(light.x, 2.6) * 1.6 * agLightMix.x;
    // The least light anything gets, so the darkest caves are not quite black.
    vec3 floorLight = vec3(0.004 * agLightMix.y) + vec3(nightVision * 0.4);
#if defined NETHER
    // No sun and no sky light: a dim haze in the colour of the biome's fog lights everything a little.
    vec3 haze = mix(vec3(0.30, 0.20, 0.16), netherColor() * 6.0, 0.5);
    vec3 ambient = haze * agSkyStrength * (0.55 + 0.45 * up) * 0.45;
    return albedo * (ambient + block + floorLight) * ambientOcclusion + albedo * emission * 2.0 * agLightMix.w;
#elif defined END
    vec3 ambient = vec3(0.16, 0.12, 0.22) * agSkyStrength * (0.55 + 0.45 * up) * 0.5;
    return albedo * (ambient + block + floorLight) * ambientOcclusion + albedo * emission * 2.0 * agLightMix.w;
#else
    vec3 l = normalize(shadowLightPosition);
    float nl = dot(normal, l);
    // Plants (sss 1) are lit mostly as the ground they grow from, as if they faced up, and a little from either side
    // since light passes through a leaf: lit by their own blades alone, they stood out bright on slopes the sun
    // has left. A tuft shades much of itself, so it takes less than the open ground; far off, where a plant is a
    // speck among block sides, a little less again. Everything else takes the light wrapped a little round its
    // edge, as Complementary Reimagined and the game itself light blocks: a face edge-on to the sun still gets
    // some of it, so sides the sun only grazes are not black beside its sunlit tops. The hand and particles (sss
    // 0.5) wrap further.
    float nlUp = max(dot(normalize(upPosition), l), 0.0);
    float tuft = mix(0.82, 0.6, smoothstep(24.0, 96.0, length(viewPos)));
    float wrapped = clamp((nl + 0.4) / 1.4, 0.0, 1.0);
    // A low sun, though, lights a tuft's blades from the side: in the golden hour grass and flowers catch it.
    float diffuse = sss > 0.75 ? mix(nlUp, 0.35 + 0.65 * abs(nl), 0.3 + 0.35 * goldenHour()) * tuft
        : mix(wrapped, 0.35 + 0.65 * abs(nl), sss * 0.7);
    // Leaves and grass let light through: seen against the sun they glow.
    float through = sss * pow(max(dot(normalize(viewPos), l), 0.0), 6.0) * 0.8 * agAirMix.w;
    float skyAccess = smoothstep(0.05, 0.35, light.y);
    float sunWeight = (diffuse + through) * skyAccess;
    vec3 lit = vec3(0.0);
    if (sunWeight > 0.0) {
        if (!hasShadow) {
            sunShadow = shadowAt(viewPos, normal, light.y);
        }
        lit = direct * sunWeight * sunShadow;
    }
    // Alpenglow: high ground sees the sun a little longer than the valleys, so for a few minutes around sunset (and
    // sunrise) peaks and high slopes facing the sun glow rose-pink while the land below is in shade. Snow, being
    // white, shows it most. The Alpenglow option (agTwilight.w) sets how strong it is.
    float hs = sunHeight();
    float alpenTime = smoothstep(-0.09, -0.03, hs) * (1.0 - smoothstep(0.0, 0.06, hs));
    if (alpenTime > 0.0) {
        float worldY = (mat3(gbufferModelViewInverse) * viewPos).y + cameraPosition.y;
        float facingSun = clamp((dot(normal, normalize(sunPosition)) + 0.3) / 1.3, 0.0, 1.0);
        lit += vec3(1.0, 0.42, 0.45) * agSunTint * agSunStrength * 1.3 * alpenTime * agTwilight.w
            * smoothstep(66.0, 120.0, worldY) * facingSun * skyAccess * (1.0 - rainStrength);
    }

    vec3 skyLight = skyAmb;
    // Half the sky's colour: shade is bluish, not blue.
    skyLight = mix(skyLight, vec3(dot(skyLight, vec3(0.2126, 0.7152, 0.0722))), 0.5);
    // In the golden hour the air itself glows with scattered sunlight, and fills the shade with a little warmth.
    skyLight += direct * vec3(1.0, 0.8, 0.6) * 0.18 * goldenHour();
    // Sky light falls off faster under cover than the light level does, so overhangs and tree shade read as shade.
    float open = light.y * light.y * light.y;
    vec3 ambient = skyLight * agSkyStrength * (0.3 + 0.7 * up) * open;
    // Sunlight bounced off the ground lights faces that look down, warm by day.
    vec3 bounce = direct * vec3(1.0, 0.85, 0.7) * (1.0 - up) * open * 0.1;
    return albedo * (lit + (ambient + bounce + block + floorLight) * ambientOcclusion) + albedo * emission * 2.0 * agLightMix.w;
#endif
}

vec3 shadeWith(vec3 albedo, vec3 viewPos, vec3 normal, vec2 light, float sss, float emission,
        bool hasShadow, inout vec3 sunShadow) {
    return shadeWithPrecomputed(albedo, viewPos, normal, light, sss, emission, hasShadow, sunShadow,
        directLight(), skyAmbient());
}

vec3 shade(vec3 albedo, vec3 viewPos, vec3 normal, vec2 light, float sss, float emission) {
    vec3 unused = vec3(0.0);
    return shadeWith(albedo, viewPos, normal, light, sss, emission, false, unused);
}
#endif
