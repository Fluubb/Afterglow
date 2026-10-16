#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/sky.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
#ifdef WATER_REFRACTION
uniform sampler2D colortex5;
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

#if WATER_REFLECTIONS > 0
// Marches the reflected ray in view space and tests it against the depth buffer; alpha 0 when nothing is hit.
vec4 screenReflection(vec3 viewPos, vec3 dir) {
    const int STEPS = WATER_REFLECTIONS == 1 ? 12 : 32;
    float stepLength = max(length(viewPos), 4.0) / float(STEPS) * 1.5;
    vec3 p = viewPos;
    for (int i = 0; i < STEPS; i++) {
        p += dir * stepLength;
        vec3 s = toScreen(p);
        if (s.x < 0.0 || s.x > 1.0 || s.y < 0.0 || s.y > 1.0 || s.z > 1.0) {
            break;
        }
        float sceneDepth = texture2D(depthtex1, s.xy).r;
        if (s.z > sceneDepth && sceneDepth < 1.0) {
            float edge = min(min(s.x, 1.0 - s.x), min(s.y, 1.0 - s.y));
            return vec4(texture2D(colortex0, s.xy).rgb, smoothstep(0.0, 0.08, edge));
        }
    }
    return vec4(0.0);
}
#endif

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    float depth0 = texture2D(depthtex0, texcoord).r;
    float depth1 = texture2D(depthtex1, texcoord).r;
    float material = floor(texture2D(colortex2, texcoord).r * 255.0 + 0.5);
    bool water = material == float(MAT_WATER) && depth0 < depth1 + 0.00001;
    if (water) {
        vec3 viewPos = viewPosition(texcoord, depth0);
        vec4 data = texture2D(colortex1, texcoord);
        vec3 n = decodeNormal(data.rg);
#ifdef WATER_REFRACTION
        vec2 bent = clamp(texcoord + n.xy * 0.02, 0.0, 1.0);
        vec3 below = texture2D(colortex5, bent).rgb * vec3(0.55, 0.8, 0.85) * agWaterTint;
        color = mix(below, color, 0.45);
#endif
#if WATER_REFLECTIONS > 0
        vec3 v = normalize(viewPos);
        vec4 hit = screenReflection(viewPos, reflect(v, n));
        float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, n), 0.0), 5.0);
        color = mix(color, hit.rgb, hit.a * fresnel);
#endif
    }
    if (isEyeInWater == 1) {
        float d = length(viewPosition(texcoord, depth0));
        color = mix(color, vec3(0.004, 0.03, 0.05) * agWaterTint * (0.3 + 0.7 * float(eyeBrightnessSmooth.y) / 240.0),
            1.0 - exp(-d * 0.1));
    } else if (isEyeInWater == 2) {
        color = mix(color, vec3(1.0, 0.3, 0.05), 0.85);
    }
    float dim = max(blindness, darknessFactor);
    if (dim > 0.0) {
        float d = length(viewPosition(texcoord, depth0));
        color *= mix(1.0, exp(-d * 0.35), dim);
    }
    gl_FragData[0] = vec4(color, 1.0);
}
