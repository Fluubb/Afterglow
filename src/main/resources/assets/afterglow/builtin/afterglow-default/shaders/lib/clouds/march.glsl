#ifndef CLOUDS_MARCH_GLSL
#define CLOUDS_MARCH_GLSL
#include "/lib/clouds/common.glsl"
// The march through a layer of cloud with depth, for the styles that have it: steps along the ray through the layer,
// gathering the light each bit of cloud sends toward the eye and how much of what lies behind it gets through.
// CLOUD_DENSITY(p, detail, stepSize) is the style's density at a world point, defined before this file is included.

// How finely the clouds are drawn (Cloud Quality): steps through the layer, and reads toward the sun for the light.
#if CLOUD_QUALITY == 1
const int CLOUD_STEPS = 8;
const int CLOUD_LIGHT_READS = 2;
const float CLOUD_DETAIL = 0.0;
#elif CLOUD_QUALITY == 3
const int CLOUD_STEPS = 24;
const int CLOUD_LIGHT_READS = 4;
const float CLOUD_DETAIL = 1.0;
#elif CLOUD_QUALITY == 4
const int CLOUD_STEPS = 40;
const int CLOUD_LIGHT_READS = 6;
const float CLOUD_DETAIL = 1.0;
#else
const int CLOUD_STEPS = 16;
const int CLOUD_LIGHT_READS = 3;
const float CLOUD_DETAIL = 1.0;
#endif

// How much light a block of the thickest cloud takes out of what passes through it.
const float CLOUD_SIGMA = 0.12;

// Interleaved gradient noise, moved on every frame so TAAU blends the march's steps together.
float cloudDither() {
    float n = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    return fract(n + mod(float(frameCounter), 1024.0) * 0.618034);
}

// How much cloud lies between a point and the sun, as optical depth: reads at growing distances toward it.
float cloudDepthToSun(vec3 worldPos, vec3 toSun) {
    const float AT[6] = float[6](1.5, 4.0, 9.0, 18.0, 30.0, 45.0);
    float tau = 0.0;
    float last = 0.0;
    for (int i = 0; i < CLOUD_LIGHT_READS; i++) {
        tau += CLOUD_DENSITY(worldPos + toSun * AT[i], 0.0, AT[i] - last) * (AT[i] - last);
        last = AT[i];
    }
    return tau * CLOUD_SIGMA * (1.0 + 0.5 * rainStrength);
}

// The light a bit of cloud at worldPos sends toward the eye, where it is this dense.
vec3 cloudLightAt(vec3 viewDir, vec3 worldPos, vec3 toSun, float density) {
    float tau = cloudDepthToSun(worldPos, toSun);
    float h = sunHeight();
    float gold = goldenHour();
    vec3 sunLight = vec3(1.0, 0.88, 0.72) * agSunTint * agSunStrength * 2.6 * pow(sunTransmittance(h + 0.04), vec3(0.8));
    sunLight *= mix(vec3(1.0), vec3(1.12, 0.9, 0.95), gold);
    vec3 sun = sunLight * smoothstep(-0.05, 0.02, h) + vec3(0.05, 0.06, 0.09) * agMoonStrength * smoothstep(0.04, 0.16, -h);
    vec3 skyLight = skyAmbient() * agSkyStrength;
    skyLight = mix(skyLight, vec3(dot(skyLight, vec3(0.2126, 0.7152, 0.0722))), 0.4 + 0.5 * gold);
    return sun * exp(-tau) * (1.0 - rainStrength * 0.7) + skyLight * 0.6;
}

// The clouds along a ray (view direction viewDir, world direction dir) between the distances in span, short of
// sceneDistance: premultiplied colour with the haze laid over it, and cover in alpha.
vec4 marchClouds(vec3 viewDir, vec3 dir, vec2 span, float sceneDistance) {
    float end = min(span.y, sceneDistance);
    if (end <= span.x) {
        return vec4(0.0);
    }
    // Long paths through the layer (rays that graze it) get more steps, up to twice the level's.
    int n = int(min(2.0 * float(CLOUD_STEPS), max(float(CLOUD_STEPS), (end - span.x) / 24.0)));
    float ds = (end - span.x) / float(n);
    vec3 toSun = mat3(gbufferModelViewInverse) * normalize(shadowLightPosition);
    float t = span.x + ds * cloudDither();
    float T = 1.0;
    vec3 color = vec3(0.0);
    float distSum = 0.0;
    for (int i = 0; i < n; i++) {
        vec3 p = onCurvedSky(cameraPosition + dir * t);
        float density = CLOUD_DENSITY(p, CLOUD_DETAIL, ds);
        if (density > 0.0) {
            float stepT = exp(-CLOUD_SIGMA * (1.0 + 0.5 * rainStrength) * density * ds);
            vec3 S = cloudLightAt(viewDir, p, toSun, density);
            color += T * S * (1.0 - stepT);
            distSum += t * T * (1.0 - stepT);
            T *= stepT;
            if (T < 0.02) {
                break;
            }
        }
        t += ds;
    }
    float alpha = 1.0 - T;
    if (alpha <= 0.0) {
        return vec4(0.0);
    }
    float d = distSum / max(alpha, 1e-4);
    return vec4(cloudHaze(color * agCloudTint, alpha, viewDir, d), alpha);
}
#endif
