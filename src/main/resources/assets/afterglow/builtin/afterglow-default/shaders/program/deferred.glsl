#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
#ifdef SHADOWS
uniform sampler2D shadowtex0;
#endif
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"
#include "/lib/rain.glsl"
#if CLOUDS == 2
#include "/lib/clouds.glsl"
#endif
varying vec2 texcoord;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

#if AO_SAMPLES > 0
// Screen-space ambient occlusion: points in the hemisphere over the surface, tested against the depth buffer. Each
// pixel and frame turns the pattern differently, and the temporal upscaler averages the noise away.
float ambientOcclusionAt(vec3 viewPos, vec3 normal) {
    float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy + float(frameCounter % 64) * 5.588,
        vec2(0.06711056, 0.00583715))));
    vec3 t = normalize(cross(normal, abs(normal.z) < 0.9 ? vec3(0.0, 0.0, 1.0) : vec3(1.0, 0.0, 0.0)));
    vec3 b = cross(normal, t);
    const float RADIUS = 0.8;
    float occlusion = 0.0;
    for (int i = 0; i < AO_SAMPLES; i++) {
        float f = (float(i) + noise) / float(AO_SAMPLES);
        float angle = (float(i) * 2.39996 + noise * 6.2831853);
        float z = 0.15 + 0.85 * fract(f * 7.31 + noise * 1.7);
        float r = sqrt(1.0 - z * z);
        vec3 s = viewPos + (t * cos(angle) * r + b * sin(angle) * r + normal * z) * RADIUS * mix(0.15, 1.0, f * f);
        vec4 clip = gbufferProjection * vec4(s, 1.0);
        vec2 uv = clip.xy / clip.w * 0.5 + 0.5;
        if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
            continue;
        }
        vec3 scene = viewPosition(uv, texture2D(depthtex0, uv).r);
        // Something nearer the camera than the sample point hides it, if it is near enough to the surface to matter
        // and rises above the surface's own plane (the other face at a block's outer edge does not).
        float near = smoothstep(0.0, 1.0, RADIUS / max(abs(viewPos.z - scene.z), 0.001));
        float above = step(0.05, dot(scene - viewPos, normal));
        occlusion += step(s.z + 0.02, scene.z) * near * above;
    }
    return 1.0 - occlusion / float(AO_SAMPLES) * 0.7;
}
#endif

#ifdef WATER_REFRACTION
/* DRAWBUFFERS:05 */
#else
/* DRAWBUFFERS:0 */
#endif
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    vec4 material = texture2D(colortex2, texcoord);
    float depth = texture2D(depthtex0, texcoord).r;
    if (material.a > 0.5 && depth < 1.0) {
        vec4 data = texture2D(colortex1, texcoord);
        vec3 viewPos = viewPosition(texcoord, depth);
        vec3 normal = decodeNormal(data.rg);
        // Rain darkens the ground under open sky and leaves puddles on flat tops; plants and lights stay dry.
        float wet = 0.0;
        float puddle = 0.0;
        if (wetness > 0.0 && material.b < 0.5 && material.g < 0.5) {
            vec3 worldPos = (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + cameraPosition;
            wet = wetAmount(data.a);
            puddle = puddleAmount(worldPos, mat3(gbufferModelViewInverse) * normal, data.a);
            color *= mix(1.0, 0.6, wet) * mix(1.0, 0.8, puddle);
        }
#if AO_SAMPLES > 0
        ambientOcclusion = ambientOcclusionAt(viewPos, normal);
#endif
        vec3 albedo = color;
        color = shade(color, viewPos, normal, data.ba, material.b, material.g);
        if (floor(material.r * 255.0 + 0.5) == float(MAT_METAL)) {
            // Metal reflects in its own colour: a sun highlight and a share of the sky, both tinted by the block.
            vec3 v = normalize(viewPos);
            float fresnel = pow(1.0 - max(dot(-v, normal), 0.0), 5.0);
            vec3 sky = skyColor(reflect(v, normal)) * agSkyStrength * data.a * data.a;
            color = mix(color, sky * albedo * 2.0, 0.2 + 0.4 * fresnel);
            color += directLight() * albedo * 10.0 * sunGlint(normal, -v, normalize(shadowLightPosition), 0.4)
                * shadowAt(viewPos, normal, data.a);
        }
        if (wet > 0.0) {
            // Wet ground shines with the sky; a puddle is a mirror, flat whatever the block under it.
            vec3 n = puddle > 0.0 ? mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0) : normal;
            vec3 v = normalize(viewPos);
            float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, n), 0.0), 5.0);
            vec3 sky = skyColor(reflect(v, n)) * agSkyStrength;
            color = mix(color, sky, fresnel * (wet * 0.3 + puddle * 0.7));
        }
        color = applyFog(color, viewPos);
    }
#if CLOUDS == 2
    else if (depth >= 1.0) {
        vec4 clouds = cloudsTo(normalize(viewPosition(texcoord, 1.0)));
        color = color * (1.0 - clouds.a) + clouds.rgb;
    }
#endif
    gl_FragData[0] = vec4(color, 1.0);
#ifdef WATER_REFRACTION
    gl_FragData[1] = vec4(color, 1.0);
#endif
}
