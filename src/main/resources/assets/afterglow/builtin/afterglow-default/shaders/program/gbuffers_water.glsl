#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
uniform sampler2D gtexture;
// Depth without translucent geometry: where the ground under the water is.
uniform sampler2D depthtex1;
#ifdef SHADOWS
uniform sampler2D shadowtex0;
#endif
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"
#include "/lib/water.glsl"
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
    if (water) {
        n = waterNormal(worldPos, n, distance);
    }
    vec3 viewNormal = mat3(gbufferModelView) * n;
    // Seen from below (from inside the water), the surface faces the camera the other way and shows no sky.
    bool below = dot(viewNormal, viewPos) > 0.0;
    if (below) {
        viewNormal = -viewNormal;
    }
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
        gl_FragData[0] = vec4(applyFog(color, viewPos), alpha);
        gl_FragData[1] = vec4(encodeNormal(viewNormal), light);
        gl_FragData[2] = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    // How far the view ray travels through the water before it meets the ground: thin water is clear, deep water
    // shows only its own colour.
    vec2 screen = gl_FragCoord.xy / vec2(viewWidth, viewHeight);
    vec4 ground = gbufferProjectionInverse * vec4(vec3(screen, texture2D(depthtex1, screen).r) * 2.0 - 1.0, 1.0);
    float thickness = below ? 0.0 : max(length(ground.xyz / ground.w) - distance, 0.0);
    float opacity = mix(0.12, 1.0, 1.0 - exp(-thickness * 0.32));

    vec3 body = mix(albedo.rgb, DEEP_WATER, 0.85) * agWaterTint;
    vec3 color = shade(body, viewPos, viewNormal, light, 0.0, 0.0);
    float alpha = below ? 0.55 : opacity;
    vec3 v = normalize(viewPos);
    if (!below) {
        // Foam where the water meets a shore or a block, broken up by the waves.
        float ripple = sin(worldPos.x * 3.1 + frameTimeCounter * 1.3) * sin(worldPos.z * 2.7 - frameTimeCounter * 1.1);
        float foam = (1.0 - smoothstep(0.0, 0.25 + 0.1 * ripple, thickness)) * smoothstep(0.5, 0.9, abs(n.y))
            * (1.0 - smoothstep(24.0, 48.0, distance));
        vec3 foamColor = shade(vec3(0.8), viewPos, mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0), light, 0.0, 0.0);
        color = mix(color, foamColor, foam * 0.6);
        alpha = max(alpha, foam * 0.6);

        // Sky reflection here; screen-space reflections are added by composite when WATER_REFLECTIONS > 0.
        float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, viewNormal), 0.0), 5.0);
        vec3 sky = skyColor(reflect(v, viewNormal)) * agSkyStrength * smoothstep(0.0, 0.6, light.y);
        color = mix(color, sky, fresnel);
        alpha = mix(alpha, 1.0, fresnel);

        // The sun's highlight. It is added on top of what shows through, so it is divided by the alpha it is blended with.
        vec3 l = normalize(shadowLightPosition);
        vec3 glint = directLight() * sunGlint(viewNormal, -v, l, 0.3) * shadowAt(viewPos, viewNormal, light.y)
            * smoothstep(0.3, 0.8, light.y);
        float glintAlpha = clamp(dot(glint, vec3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
        float newAlpha = alpha + glintAlpha * (1.0 - alpha);
        color = (color * alpha + glint) / max(newAlpha, 0.001);
        alpha = newAlpha;
    }
    gl_FragData[0] = vec4(applyFog(color, viewPos), alpha);
    gl_FragData[1] = vec4(encodeNormal(viewNormal), light);
    gl_FragData[2] = vec4(float(MAT_WATER) / 255.0, 0.0, 0.0, 1.0);
}
