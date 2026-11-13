#define CLOUDS_NO_MARCH
#define SIMPLE_SHADOW
#define WATER_REFLECTION_WAVES
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/sky.glsl"
#include "/lib/rain.glsl"
#include "/lib/reflect.glsl"
#include "/lib/fog.glsl"
#include "/lib/water.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
// The picture before the water was drawn (deferred1).
uniform sampler2D colortex5;
#include "/lib/lighting.glsl"
#include "/lib/voxels.glsl"
#include "/lib/view.glsl"
varying vec2 texcoord;

#if REFLECTIONS > 0
const vec2 REFLECTION_REACH = vec2(0.6, 0.55);

vec2 onScreen(vec2 uv) {
    return clamp(uv, 0.001, 0.999);
}

float edgeFade(vec2 uv, vec3 seen) {
    vec2 c = abs(uv - 0.5) / REFLECTION_REACH;
    vec2 e = c * c;
    e *= e;
    e *= e;
    e.x *= e.x;
    float border = clamp(1.0 - pow(max(c.x, c.y), 50.0), 0.0, 1.0);
    float luma = dot(seen, vec3(0.2126, 0.7152, 0.0722));
    return border * pow(max((1.0 - e.x) * (1.0 - e.y), 0.0), 2.0 + 3.0 * luma / (1.0 + luma));
}

vec4 screenReflection(vec3 viewPos, vec3 dir, out float hitDistance, out bool unsure) {
    hitDistance = 1e9;
    unsure = false;
    const int STEPS = SCREEN_REFLECTION_STEPS;
    float reach = far * 2.0;
    if (dir.z > 0.0) {
        reach = min(reach, (-near * 2.0 - viewPos.z) / dir.z);
    }
    vec3 endPos = viewPos + dir * reach;
    vec4 c0 = gbufferProjection * vec4(viewPos, 1.0);
    vec4 c1 = gbufferProjection * vec4(endPos, 1.0);
    float k0 = 1.0 / c0.w;
    float k1 = 1.0 / c1.w;
    vec2 s0 = c0.xy * k0 * 0.5 + 0.5;
    vec2 d = c1.xy * k1 * 0.5 + 0.5 - s0;
    vec2 low = 0.5 - REFLECTION_REACH;
    vec2 high = 0.5 + REFLECTION_REACH;
    float tMax = 1.0;
    if (d.x > 0.0) tMax = min(tMax, (high.x - s0.x) / d.x); else if (d.x < 0.0) tMax = min(tMax, (low.x - s0.x) / d.x);
    if (d.y > 0.0) tMax = min(tMax, (high.y - s0.y) / d.y); else if (d.y < 0.0) tMax = min(tMax, (low.y - s0.y) / d.y);
    if (tMax <= 0.0) {
        return vec4(0.0);
    }
    float z0 = viewPos.z * k0;
    float z1 = endPos.z * k1;
    float previousT = 0.0;
    float previousRay = -viewPos.z;
    vec2 lastUv = s0;
    bool hidden = false;
    bool passedBehind = false;
    for (int i = 1; i <= STEPS; i++) {
        float u = float(i) / float(STEPS);
        float t = tMax * (u * mix(0.6, 1.0, u));
        vec2 uv = s0 + d * t;
        float ray = -mix(z0, z1, t) / mix(k0, k1, t);
        float raw = texture2D(depthtex1, onScreen(uv)).r;
        float scene = linearDepth(raw);
        if (ray > scene && raw < 1.0 && scene > 1.5) {
            float thickness = (ray - previousRay) * 2.0 + 1.0 + scene * 0.2;
            if (ray - scene >= thickness) {
                passedBehind = true;
            } else {
                float a = previousT;
                float b = t;
                for (int j = 0; j < 5; j++) {
                    float m = 0.5 * (a + b);
                    vec2 q = onScreen(s0 + d * m);
                    if (-mix(z0, z1, m) / mix(k0, k1, m) > linearDepth(texture2D(depthtex1, q).r)) {
                        b = m;
                    } else {
                        a = m;
                    }
                }
                uv = s0 + d * b;
                vec3 seen = texture2D(colortex0, onScreen(uv)).rgb;
                float shown = edgeFade(uv, seen);
                vec2 e = pow(abs(uv - 0.5) / REFLECTION_REACH, vec2(8.0));
                float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy + 5.588238 * float(frameCounter % 64),
                    vec2(0.06711056, 0.00583715))));
                vec2 read = onScreen(uv + vec2(0.0, (noise - 0.5) * 0.05 * (e.x + e.y)));
                float hitRaw = texture2D(depthtex1, read).r;
                hitDistance = length(viewPosition(read, hitRaw) - viewPos);
                float front = linearDepth(texture2D(depthtex0, read).r);
                bool coveredNear = front < linearDepth(hitRaw) - 0.25 && front < -viewPos.z - 0.25;
                seen = coveredNear ? texture2D(colortex5, read).rgb : texture2D(colortex0, read).rgb;
                bool underWater = !coveredNear && floor(texture2D(colortex2, read).r * 255.0 + 0.5) == float(MAT_WATER);
                if (!underWater && dot(decodeNormal(texture2D(colortex1, read).rg), dir) > 0.1) {
                    seen *= 0.15;
                    unsure = true;
                }
                float inFront = clamp(linearDepth(texture2D(depthtex1, onScreen(uv)).r) + viewPos.z + 3.0, 0.0, 1.0);
                shown *= inFront;
                unsure = unsure || inFront < 1.0 || passedBehind;
                return vec4(seen, shown);
            }
        }
        previousT = t;
        previousRay = ray;
        lastUv = uv;
        hidden = ray > scene + 1.0 && raw < 1.0 && scene > 1.5 && abs(scene + viewPos.z) < 16.0;
    }
    if (hidden) {
        vec3 cover = texture2D(colortex0, onScreen(lastUv)).rgb * 0.15;
        unsure = true;
        return vec4(cover, edgeFade(lastUv, cover) * 0.85);
    }
    unsure = passedBehind;
    return vec4(0.0);
}

#include "/lib/worldtrace.glsl"

vec4 overReflection(vec4 front, vec4 back) {
    float shown = front.a + back.a * (1.0 - front.a);
    return shown > 0.0 ? vec4((front.rgb * front.a + back.rgb * back.a * (1.0 - front.a)) / shown, shown) : vec4(0.0);
}

vec4 reflectionHitFrom(vec3 viewPos, vec3 worldRay, vec3 dir) {
    float hitDistance;
    bool unsure;
#if defined WORLD_REFLECTIONS && REFLECTIONS == 2
    return worldReflectionFrom(viewPos, worldRay, dir, 1e9);
#elif defined WORLD_REFLECTIONS
    vec4 screen = screenReflection(viewPos, dir, hitDistance, unsure);
    if (screen.a >= 0.995 && !unsure) {
        return screen;
    }
    float maxWorld = screen.a >= 0.995 ? hitDistance + 1.0 : 1e9;
    vec4 world = worldReflectionFrom(viewPos, worldRay, dir, maxWorld);
    float lead = hitDistance - worldReflectionDistance;
    if (world.a > 0.0 && (screen.a <= 0.0 || lead > 0.75 || (unsure && lead > -1.0))) {
        return overReflection(world, screen);
    }
    return overReflection(screen, world);
#else
    return screenReflection(viewPos, dir, hitDistance, unsure);
#endif
}

vec4 reflectionHit(vec3 viewPos, vec3 dir) {
    return reflectionHitFrom(viewPos, (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz, dir);
}
#endif

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#if REFLECTIONS > 0
    if (isEyeInWater != 1) {
        float depth0 = texture2D(depthtex0, texcoord).r;
        float depth1 = texture2D(depthtex1, texcoord).r;
        if (depth0 < depth1 || wetness > 0.0) {
            vec4 surface = texture2D(colortex2, texcoord);
            float material = floor(surface.r * 255.0 + 0.5);
            if (material == float(MAT_WATER) && depth0 < depth1 + 0.00001) {
                vec3 viewPos = viewPosition(texcoord, depth0);
                vec3 worldRay = mat3(gbufferModelViewInverse) * viewPos;
                float dist = length(viewPos);
                vec4 data = texture2D(colortex1, texcoord);
                vec3 n = decodeNormal(data.rg);
                vec3 up = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
                if (dot(n, up) > 0.5) {
                    vec3 groundBelow = viewPosition(texcoord, depth1);
                    float waterDepth = max(dot(vec3(gbufferModelViewInverse[0].y, gbufferModelViewInverse[1].y, gbufferModelViewInverse[2].y), viewPos - groundBelow), 0.0);
                    vec3 worldPos = worldRay + cameraPosition;
                    vec2 ripple = rippleSlope(worldPos, dist);
                    vec2 slope;
                    vec2 swell;
                    float crest;
                    waterWaves(worldPos, dist, surface.gb * 2.0 - 1.0, waveRoom(waterDepth), slope, swell, crest);
                    n = mat3(gbufferModelView) * reflectionNormal(slope, ripple + swell * 0.9, dist);
                }
                vec3 v = viewPos / dist;
                float fresnel = waterFresnel(v, n);
                float visibility = fresnel * (1.0 - fogAmountWorld(viewPos, worldRay, dist));
                if (visibility > 0.004) {
                    vec3 r = reflect(v, n);
                    vec4 hit = reflectionHitFrom(viewPos, worldRay, r);
                    if (hit.a > 0.0) {
                        color += (hit.rgb - reflectedSky(r, data.a)) * hit.a * visibility;
                    }
                }
            } else if (wetness > 0.0 && depth0 == depth1 && depth0 < 1.0) {
                vec4 data = texture2D(colortex1, texcoord);
                vec3 viewPos = viewPosition(texcoord, depth0);
                vec3 worldPos = (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + cameraPosition;
                float puddle = puddleAmount(worldPos, mat3(gbufferModelViewInverse) * decodeNormal(data.rg), data.a);
                if (puddle > 0.0) {
                    vec3 n = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
                    vec3 v = normalize(viewPos);
                    vec3 r = reflect(v, n);
                    vec4 hit = reflectionHit(viewPos, r);
                    if (hit.a > 0.0) {
                        float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, n), 0.0), 5.0);
                        float shown = fresnel * (wetAmount(data.a) * 0.3 + puddle * 0.7);
                        color += (hit.rgb - skyColor(r) * agSkyStrength - sunSeen(r)) * hit.a * shown * (1.0 - fogAmount(viewPos));
                    }
                }
            }
        }
    }
#endif
    gl_FragData[0] = vec4(color, 1.0);
}
