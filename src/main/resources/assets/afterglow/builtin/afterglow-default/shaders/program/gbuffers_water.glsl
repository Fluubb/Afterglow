#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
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

// The deep colour of water: what it scatters back once it is too thick to see through. Linear light.
const vec3 DEEP_WATER = vec3(0.004, 0.028, 0.045);

/* DRAWBUFFERS:012 */
void main() {
    vec4 albedo = texture2D(gtexture, texcoord) * tint;
    albedo.rgb = pow(albedo.rgb, vec3(2.2));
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
    vec4 ground = gbufferProjectionInverse * vec4(vec3(screen, texture2D(depthtex1, screen).r) * 2.0 - 1.0, 1.0);
    vec3 groundView = ground.xyz / ground.w;
    float pathThrough = max(length(groundView) - distance, 0.0);
    float depth = max(worldPos.y - ((gbufferModelViewInverse * vec4(groundView, 1.0)).y + cameraPosition.y), 0.0);
    if (top) {
        flow = waterFlow(n);
        slope = waterSlope(worldPos, distance, flow, waveRoom(depth));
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
    if (!water) {
        vec3 color = shade(albedo.rgb, viewPos, viewNormal, light, 0.0, 0.0);
        float alpha = albedo.a;
        if (isGlass > 0.5 && !below) {
            // Glass and ice are smooth: they reflect the sky and catch the sun, as water does.
            vec3 v = normalize(viewPos);
            float fresnel = 0.04 + 0.96 * pow(1.0 - max(dot(-v, viewNormal), 0.0), 5.0);
            vec3 sky = skyColor(reflect(v, viewNormal)) * agSkyStrength * smoothstep(0.0, 0.6, light.y);
            vec3 glint = directLight() * sunGlint(viewNormal, -v, normalize(shadowLightPosition), 0.2)
                * shadowAt(viewPos, viewNormal, light.y) * smoothstep(0.3, 0.8, light.y);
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
        body = mix(albedo.rgb, DEEP_WATER, 1.0 - 0.15 * agWaterStyle.x);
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
    vec3 color = shade(body, viewPos, viewNormal, light, 0.0, 0.0);
    float alpha = below ? 0.55 : opacity;
    vec3 v = normalize(viewPos);
    vec3 calm = top && !below ? mat3(gbufferModelView) * reflectionNormal(slope, ripple, distance) : viewNormal;
    if (!below) {
        // Foam where the water meets a shore or a block, broken up by the waves.
        float ripple = sin(worldPos.x * 3.1 + frameTimeCounter * 1.3) * sin(worldPos.z * 2.7 - frameTimeCounter * 1.1);
        float edge = 1.0 - smoothstep(0.0, 0.25 + 0.1 * ripple, vertical);
        // Lines of foam washing in toward the shore: crests of a wave whose phase runs with the water's thickness, so
        // they move to where it thins, broken up along their length by noise.
        float crest = fract(vertical * 1.6 + frameTimeCounter * 0.3 + waveNoise(worldPos.xz * 0.35).x * 0.6);
        float lines = smoothstep(0.82, 0.95, crest) * (1.0 - smoothstep(0.92, 1.0, crest))
            * smoothstep(0.35, 0.65, waveNoise(worldPos.xz * 0.8 + frameTimeCounter * 0.1).x)
            * (1.0 - smoothstep(0.3, 1.4, vertical));
        // Fast water breaks white: streaks of foam carried along with the flow where it runs down a slope.
        float rush = smoothstep(0.3, 1.0, length(flow))
            * smoothstep(0.55, 0.85, waveNoise((worldPos.xz - flow * frameTimeCounter * 2.5) * vec2(1.6, 1.6)).x);
        float foam = max(max(edge, lines * 0.7), rush * 0.6) * smoothstep(0.5, 0.9, abs(n.y))
            * (1.0 - smoothstep(24.0, 48.0, distance)) * agWaterLook.y;
        if (!top) {
            // A falling sheet of water (the sides of a waterfall): long pale streaks pouring down it, drawn out
            // upright and sliding down, broken into strands across the face.
            vec2 face = normalize(worldNormal.xz + vec2(0.0001, 0.0));
            float across = dot(worldPos.xz, vec2(-face.y, face.x));
            float pour = waveNoise(vec2(across * 3.0, (worldPos.y + frameTimeCounter * 4.0) * 0.45)).x;
            float strands = smoothstep(0.35, 0.65, waveNoise(vec2(across * 7.0, worldPos.y * 0.2)).x);
            foam = max(foam, smoothstep(0.5, 0.85, pour) * mix(0.4, 1.0, strands) * 0.8 * agWaterLook.y
                * (1.0 - smoothstep(24.0, 64.0, distance)));
        }
        vec3 foamColor = shade(vec3(0.8), viewPos, mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0), light, 0.0, 0.0);
        color = mix(color, foamColor, min(foam * 0.6, 1.0));
        alpha = max(alpha, min(foam * 0.6, 1.0));
        if (streaks > 0.0) {
            // Glass: the texture's light streaks, pale and of the water's colour, lie on the surface.
            vec3 streakColor = shade(mix(hue, vec3(1.0), 0.6) * 0.6 * agWaterTint, viewPos, viewNormal, light, 0.0, 0.0);
            color = mix(color, streakColor, streaks * 0.35);
            alpha = max(alpha, streaks * 0.35);
        }

        // In light blended over what is behind: the water's own colour where it is not reflecting, the sky (with
        // its clouds) where it is, and the sun's glint. What is reflected is not seen through, so the reflection
        // takes its share of the alpha too. composite swaps the scene in for the sky where its rays find it.
        float fresnel = waterFresnel(v, calm);
        vec3 premultiplied = color * alpha * (1.0 - fresnel) + reflectedSky(reflect(v, calm), light.y) * fresnel;
        alpha = alpha * (1.0 - fresnel) + fresnel;
        // The glint follows the full waves, so the sun's path on the water sparkles. Far off, where the waves have
        // calmed to a mirror, the many small waves too fine to draw still scatter it: a rougher glint there spreads
        // the sun into a wide path of light across the water instead of one thin line.
        float glintRoughness = mix(0.18, 0.38, smoothstep(16.0, 160.0, length(viewPos)));
        vec3 l = normalize(shadowLightPosition);
        vec3 sunOnWater = directLight() * shadowAt(viewPos, viewNormal, light.y) * smoothstep(0.3, 0.8, light.y);
        premultiplied += sunOnWater * sunGlint(viewNormal, -v, l, glintRoughness) * 0.35;
        // Light through the waves: looking across the water toward a low sun, the sides of the waves facing the eye
        // are thin enough near their crests for its light to pass through, and glow green-blue.
        if (top) {
            vec3 vWorld = mat3(gbufferModelViewInverse) * v;
            vec3 lWorld = mat3(gbufferModelViewInverse) * l;
            vec2 viewFlat = normalize(vWorld.xz + vec2(0.0001, 0.0));
            float against = pow(max(dot(viewFlat, normalize(lWorld.xz + vec2(0.0001, 0.0))), 0.0), 3.0)
                * (1.0 - smoothstep(0.15, 0.6, lWorld.y));
            float facing = clamp(dot(slope, viewFlat) * 5.0, 0.0, 1.0);
            vec3 through = vec3(0.12, 0.55, 0.45) * agWaterTint * mix(vec3(1.0), agWaterColor, 0.6);
            premultiplied += sunOnWater * through * against * facing * 0.18 * (1.0 - fresnel)
                * (1.0 - smoothstep(24.0, 96.0, distance));
        }
        // Glitter: each texel of the surface (sixteen to a block) is a tiny facet tipped its own way, now and then
        // turning to flash the sun at the eye. Seen as a wide fan of twinkling points on the water toward the sun,
        // strongest when the sun is low; too fine to see far off, where the rough glint above stands in for it.
        vec2 cell = floor(worldPos.xz * 16.0);
        float seed = fract(sin(dot(cell, vec2(12.9898, 78.233))) * 43758.5453);
        float flash = 0.5 + 0.5 * sin(frameTimeCounter * (1.2 + 2.4 * seed) + seed * 40.0);
        float facet = smoothstep(0.55, 1.0, flash) * step(0.7, fract(seed * 7.13));
        // The Water Glitter option (agTwilight2.y) sets how bright it is.
        premultiplied += sunOnWater * sunGlint(viewNormal, -v, l, 0.42) * facet * 18.0 * (0.35 + 0.65 * goldenHour())
            * agTwilight2.y
            * (1.0 - smoothstep(32.0, 72.0, distance));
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
