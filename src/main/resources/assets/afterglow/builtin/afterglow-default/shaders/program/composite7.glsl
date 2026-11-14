#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/sky.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex4;
const bool colortex0MipmapEnabled = true;
varying vec2 texcoord;

// Auto exposure. colortex4 is never cleared between frames, so it still holds the exposure of the frame before; this
// eases it toward the one the picture asks for now. Only a small block in a corner works it out: final reads it there.
// r is the exposure, g the log2 of the scene's brightness the eye has adapted to (final's low-light colour reads it).
const float EXPOSURE_CORNER = 0.02;

// The histogram: log2 luminance from LOG_LOW to LOG_LOW + BINS / 2, half a stop a bin.
const int BINS = 36;
const float LOG_LOW = -14.0;
// The darkest and the brightest of the picture are left out of the mean: black corners and the sun do not move it.
const float SKIP_DARK = 0.08;
const float SKIP_BRIGHT = 0.04;

/* DRAWBUFFERS:4 */
void main() {
    if (texcoord.x > EXPOSURE_CORNER || texcoord.y > EXPOSURE_CORNER) {
        gl_FragData[0] = vec4(0.0);
        return;
    }
    // A grid over a small mip, as wide as the picture is: every sample falls in a bin, weighted by the metering.
    // agExposureMix.w: 0 the whole picture alike, 1 weighted to the centre, 2 a spot in the middle.
    float bins[BINS];
    float sums[BINS];
    for (int i = 0; i < BINS; i++) {
        bins[i] = 0.0;
        sums[i] = 0.0;
    }
    float total = 0.0;
    float aspect = viewWidth / max(viewHeight, 1.0);
    for (int y = 0; y < 9; y++) {
        for (int x = 0; x < 16; x++) {
            vec2 uv = (vec2(float(x), float(y)) + 0.5) / vec2(16.0, 9.0);
            vec2 off = (uv - 0.5) * vec2(aspect, 1.0);
            float centre = 1.0 - smoothstep(0.0, 0.9, length(off));
            float spot = 1.0 - smoothstep(0.08, 0.22, length(off));
            float w = agExposureMix.w < 0.5 ? 1.0 : agExposureMix.w < 1.5 ? 0.15 + centre : 0.002 + spot;
            float luma = dot(texture2DLod(colortex0, uv, 4.0).rgb, vec3(0.2126, 0.7152, 0.0722));
            float ev = log2(max(luma, 1e-6));
            int bin = int(clamp((ev - LOG_LOW) * 2.0, 0.0, float(BINS - 1)));
            bins[bin] += w;
            // The sun and glowing blocks are far brighter than anything they light: capped, they do not darken the
            // whole picture even when they are many.
            sums[bin] += min(ev, 2.0) * w;
            total += w;
        }
    }
    // The weighted mean of the log over the bins between the two cuts, taking the part of each bin that lies between.
    float low = total * SKIP_DARK;
    float high = total * (1.0 - SKIP_BRIGHT);
    float seen = 0.0;
    float sum = 0.0;
    float weight = 0.0;
    for (int i = 0; i < BINS; i++) {
        float inside = clamp(min(seen + bins[i], high) - max(seen, low), 0.0, bins[i]);
        if (bins[i] > 0.0) {
            sum += sums[i] / bins[i] * inside;
        }
        weight += inside;
        seen += bins[i];
    }
    float scene = weight > 0.0 ? sum / weight : log2(0.09);
    // Only part of the way to the key (agExposureMix.x): a dark place stays darker than a bright one, as it looks to
    // the eye, and nights and caves are not lifted into grey. agExposureMix.z is how far it may brighten, in stops;
    // agExposureDarken how far it may darken. The Nether and the End are dark all over and may be lifted more.
#if defined NETHER || defined END
    float most = agExposureMix.z + 0.6;
#else
    float most = agExposureMix.z;
#endif
    float targetEv = clamp(agExposureMix.x * (log2(0.09) - scene), -agExposureDarken, most);
#if !defined NETHER && !defined END
    // A golden hour with the sun up is seen a little brighter than the meter would make it, as the eye takes it:
    // the bright low sun and its glow in view would otherwise stop the warm land down into murk.
    targetEv += 0.4 * goldenHour() * smoothstep(0.0, 0.05, sunHeight());
#endif
    vec2 previous = texture2D(colortex4, vec2(EXPOSURE_CORNER * 0.4)).rg;
    float ev = targetEv;
    float adapted = scene;
    if (previous.r > 0.0) {
        // Eyes adjust to the dark more slowly than to the light; agExposureMix.y speeds both up or slows them down.
        float previousEv = log2(previous.r);
        float rate = (targetEv > previousEv ? 1.2 : 2.5) * agExposureMix.y;
        float step = 1.0 - exp(-frameTime * rate);
        ev = mix(previousEv, targetEv, step);
        adapted = mix(previous.g, scene, step);
    }
    gl_FragData[0] = vec4(exp2(ev), adapted, 0.0, 1.0);
}
