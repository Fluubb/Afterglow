#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
uniform sampler2D gtexture;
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

/* DRAWBUFFERS:012 */
void main() {
    vec4 albedo = texture2D(gtexture, texcoord) * tint;
    albedo.rgb = pow(albedo.rgb, vec3(2.2));
    vec2 light = lightLevels(lmcoord);
    vec3 n = normalize(worldNormal);
    float alpha = albedo.a;
    if (isWater > 0.5) {
        n = waterNormal(worldPos, n);
        albedo.rgb = mix(albedo.rgb, vec3(0.008, 0.045, 0.08), 0.7) * agWaterTint;
        alpha = 0.55;
    }
    vec3 viewNormal = mat3(gbufferModelView) * n;
    // Seen from below (from inside the water), the surface faces the camera the other way and shows no sky.
    bool below = dot(viewNormal, viewPos) > 0.0;
    if (below) {
        viewNormal = -viewNormal;
    }
    vec3 color = shade(albedo.rgb, viewPos, viewNormal, light, 0.0, 0.0);
    if (isWater > 0.5 && !below) {
        // Sky reflection here; screen-space reflections are added by composite when WATER_REFLECTIONS > 0.
        vec3 v = normalize(viewPos);
        float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, viewNormal), 0.0), 5.0);
        vec3 sky = skyColor(reflect(v, viewNormal)) * agSkyStrength * smoothstep(0.0, 0.6, light.y);
        color = mix(color, sky, fresnel);
        alpha = mix(alpha, 1.0, fresnel);
    }
    gl_FragData[0] = vec4(applyFog(color, viewPos), alpha);
    gl_FragData[1] = vec4(encodeNormal(viewNormal), light);
    gl_FragData[2] = vec4((isWater > 0.5 ? float(MAT_WATER) : 0.0) / 255.0, 0.0, 0.0, 1.0);
}
