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
        color = shade(color, viewPos, normal, data.ba, material.b, material.g);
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
