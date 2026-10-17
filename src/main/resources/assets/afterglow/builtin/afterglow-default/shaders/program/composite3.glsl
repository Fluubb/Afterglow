#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex4;
const bool colortex0MipmapEnabled = true;
varying vec2 texcoord;

// Auto exposure. colortex4 is never cleared between frames, so it still holds the exposure of the frame before; this
// eases it toward the one the picture asks for now. Only a small block in a corner works it out: final reads it there.
const float EXPOSURE_CORNER = 0.02;

/* DRAWBUFFERS:4 */
void main() {
    if (texcoord.x > EXPOSURE_CORNER || texcoord.y > EXPOSURE_CORNER) {
        gl_FragData[0] = vec4(0.0);
        return;
    }
    // The mean of the log of luminance over a grid on a small mip, weighted to the centre: one bright patch of sky
    // darkens the picture far less than it would in a plain mean.
    float sum = 0.0;
    float weights = 0.0;
    for (int y = 0; y < 8; y++) {
        for (int x = 0; x < 8; x++) {
            vec2 uv = (vec2(float(x), float(y)) + 0.5) / 8.0;
            float w = 1.0 - 1.2 * length(uv - 0.5);
            float luma = dot(texture2DLod(colortex0, uv, 5.0).rgb, vec3(0.2126, 0.7152, 0.0722));
            // The sun and glowing blocks are far brighter than anything they light: capped, they do not darken
            // the whole picture.
            sum += log2(clamp(luma, 0.00001, 4.0)) * w;
            weights += w;
        }
    }
    // Only part of the way to the key: a dark place stays darker than a bright one, as it looks to the eye, and
    // nights and caves are not lifted into grey. The Nether and the End are dark all over and may be lifted more.
#if defined NETHER || defined END
    const float MOST = 2.5;
#else
    const float MOST = 1.6;
#endif
    float target = clamp(exp2(0.7 * (log2(0.09) - sum / weights)), 0.35, MOST);
    float previous = texture2D(colortex4, vec2(EXPOSURE_CORNER * 0.4)).r;
    float exposure = target;
    if (previous > 0.0) {
        // Eyes adjust to the dark more slowly than to the light.
        float rate = target > previous ? 1.2 : 2.5;
        exposure = exp2(mix(log2(previous), log2(target), 1.0 - exp(-frameTime * rate)));
    }
    gl_FragData[0] = vec4(exposure, 0.0, 0.0, 1.0);
}
