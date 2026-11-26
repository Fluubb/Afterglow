// The first deferred pass: ambient occlusion, the sunlight along each view ray and the soft shadow, worked out with a
// 4x4 pattern of turns and starts that does not change from frame to frame, into colortex6. The passes that use them (deferred1 and
// composite) average each 4x4 block back together, so neither the pattern nor any noise reaches the picture or the
// temporal upscaler.
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/view.glsl"
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
#ifdef SHADOWS
#include "/lib/lighting.glsl"
#endif
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0 && !defined NETHER && !defined END
#include "/lib/water.glsl"
#endif
varying vec2 texcoord;

// 0 to 1 in sixteen even steps over each 4x4 block of pixels, neighbours far apart (a Bayer matrix).
float pattern() {
    ivec2 p = ivec2(mod(gl_FragCoord.xy, 4.0));
    int i = p.x + p.y * 4;
    const float BAYER[16] = float[16](0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0, 3.0, 11.0, 1.0, 9.0, 15.0, 7.0, 13.0, 5.0);
    return (BAYER[i] + 0.5) / 16.0;
}

#if AO_SAMPLES > 0
// Points in the hemisphere over the surface, tested against the depth buffer.
float ambientOcclusionAt(vec3 viewPos, vec3 normal, float noise) {
    vec3 t = normalize(cross(normal, abs(normal.z) < 0.9 ? vec3(0.0, 0.0, 1.0) : vec3(1.0, 0.0, 0.0)));
    vec3 b = cross(normal, t);
    const float RADIUS = 0.8;
    const mat2 GOLDEN_ROT = mat2(-0.73739372, 0.67546318, -0.67546318, -0.73739372);
    float baseAngle = noise * 6.2831853;
    vec2 dir = vec2(cos(baseAngle), sin(baseAngle));
    float occlusion = 0.0;
    for (int i = 0; i < AO_SAMPLES; i++) {
        vec2 curDir = dir;
        dir = GOLDEN_ROT * dir;
        float f = (float(i) + noise) / float(AO_SAMPLES);
        float z = 0.15 + 0.85 * fract(f * 7.31 + noise * 1.7);
        float r = sqrt(1.0 - z * z);
        vec3 s = viewPos + (t * curDir.x * r + b * curDir.y * r + normal * z) * RADIUS * mix(0.15, 1.0, f * f);
        vec4 clip = gbufferProjection * vec4(s, 1.0);
        vec2 uv = clip.xy / clip.w * 0.5 + 0.5;
        if (clip.w <= 0.0 || uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
            continue;
        }
        vec3 scene = s * (-linearDepth(texture2D(depthtex0, uv).r) / s.z);
        // Something nearer the camera than the sample point hides it, if it is near enough to the surface to matter
        // and rises above the surface's own plane (the other face at a block's outer edge does not).
        float near = smoothstep(0.0, 1.0, RADIUS / max(abs(viewPos.z - scene.z), 0.001));
        float above = step(0.05, dot(scene - viewPos, normal));
        occlusion += step(s.z + 0.02, scene.z) * near * above;
    }
    return 1.0 - occlusion / float(AO_SAMPLES) * 0.7;
}
#endif

#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
// How much of the view ray up to viewPos the sun reaches: marched through the shadow map.
float sunAlongRay(vec3 viewPos, float noise) {
    float distance = min(length(viewPos), shadowDistance * 0.9);
    vec3 dir = normalize(viewPos);
    float stepLength = distance / float(VOLUMETRIC_LIGHT);
    mat4 toShadow = shadowProjection * shadowModelView * gbufferModelViewInverse;
    vec3 stepVec = mat3(toShadow) * (dir * stepLength);
    vec3 ray = (toShadow * vec4(0.0, 0.0, 0.0, 1.0)).xyz + stepVec * noise;
    float lit = 0.0;
    for (int i = 0; i < VOLUMETRIC_LIGHT; i++) {
        vec2 dxy = distortShadow(ray.xy);
        vec3 p = vec3(dxy, ray.z * SHADOW_Z_SCALE) * 0.5 + 0.5;
        lit += (p.x >= 0.0 && p.x <= 1.0 && p.y >= 0.0 && p.y <= 1.0)
            ? step(p.z - 0.0005, texture2D(shadowtex0, p.xy).r) : 1.0;
        ray += stepVec;
    }
    return lit / float(VOLUMETRIC_LIGHT);
}
#endif

#if defined SHADOWS && VOLUMETRIC_LIGHT > 0 && !defined NETHER && !defined END
// Under water: how much sunlight the water along the view holds, nearer water counting for more as it does in the
// haze, each point lit by the shadow map and by the waves focusing light onto it from the surface. The shade of a
// pier or a cliff becomes one dark column through the water, and the lit water glimmers. 1 for evenly lit water;
// stored divided by 2.5 to fit.
float waterLightAlongRay(vec3 viewPos, float noise) {
    float distance = min(length(viewPos), 32.0);
    vec3 dir = normalize(viewPos);
    vec3 toLight = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    // Glimmer above 1 (the underwater style and Glimmer) is left to composite3's shafts: here it would swing dark
    // samples below 0 and bright ones past what the stored 8 bits hold.
    float glimmer = dayAmount() * (1.0 - rainStrength) * min(agUnderShafts.w, 1.0);
    float stepLength = distance / float(VOLUMETRIC_LIGHT);
    mat4 toShadow = shadowProjection * shadowModelView * gbufferModelViewInverse;
    vec3 stepVec = mat3(toShadow) * (dir * stepLength);
    vec3 ray = (toShadow * vec4(0.0, 0.0, 0.0, 1.0)).xyz + stepVec * noise;
    float sum = 0.0;
    float weights = 0.0;
    for (int i = 0; i < VOLUMETRIC_LIGHT; i++) {
        float t = stepLength * (float(i) + noise);
        vec3 v = dir * t;
        vec3 world = (gbufferModelViewInverse * vec4(v, 1.0)).xyz + cameraPosition;
        vec2 dxy = distortShadow(ray.xy);
        vec3 p = vec3(dxy, ray.z * SHADOW_Z_SCALE) * 0.5 + 0.5;
        float visible = (p.x >= 0.0 && p.x <= 1.0 && p.y >= 0.0 && p.y <= 1.0)
            ? step(p.z - 0.0005, texture2D(shadowtex0, p.xy).r) : 1.0;
        float w = exp(-t * 0.04 * agWaterMood.x);
        sum += visible * mix(1.0, causticGlow(causticEntry(world, toLight, waterSurfaceGuess())), glimmer) * w;
        weights += w;
        ray += stepVec;
    }
    return sum / weights / 2.5;
}
#endif

/* DRAWBUFFERS:6 */
void main() {
    float depth = texture2D(depthtex0, texcoord).r;
    vec3 viewPos = viewPosition(texcoord, depth);
    float noise = pattern();
    float ao = 1.0;
    float shadow = 1.0;
    vec4 mat = texture2D(colortex2, texcoord);
    if (mat.a > 0.5 && depth < 1.0) {
        vec4 gdata = texture2D(colortex1, texcoord);
        vec3 normal = decodeNormal(gdata.rg);
#if AO_SAMPLES > 0
        ao = ambientOcclusionAt(viewPos, normal, noise);
#endif
#if defined SHADOWS && SHADOW_TAPS > 1
        bool litSide = gdata.a > 0.05 && (mat.b >= 0.01
            || dot(normal, normalize(shadowLightPosition)) > -0.4
            || floor(mat.r * 255.0 + 0.5) == float(MAT_METAL));
        if (!litSide) {
            shadow = 0.0;
        } else {
            vec3 p;
            float bias;
            if (shadowCoord(viewPos, normal, p, bias)) {
                shadow = softShadow(p, bias, noise * 6.2831853);
            }
        }
#endif
    }
    float sun = 1.0;
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
#if !defined NETHER && !defined END
    sun = isEyeInWater == 1 ? waterLightAlongRay(viewPos, noise) : sunAlongRay(viewPos, noise);
#else
    sun = sunAlongRay(viewPos, noise);
#endif
#endif
    gl_FragData[0] = vec4(ao, sun, shadow, 1.0);
}
