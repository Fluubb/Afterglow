#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
uniform sampler2D colortex0;
#ifdef AFTERGLOW_PASS_EXPOSURE
// One texel, written by Afterglow's exposure pass: r the exposure, g the log2 brightness the eye has adapted to.
uniform sampler2D exposure_sampler;
#endif
#ifdef AFTERGLOW_PASS_BLOOM
// Written by Afterglow's bloom pass.
uniform sampler2D bloom_sampler;
#endif
varying vec2 texcoord;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

vec3 acesFit(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

// Soft: Timothy Lottes's curve as Complementary Reimagined shapes it (contrast 1.05, mid grey 0.25 kept, rolling off
// up to 8), close to how the game itself looks. The darkest colours mostly skip the curve so shade stays readable and
// keeps its colour, they lose a quarter of their saturation, and the very brightest drift toward white. The rest
// gains a little colour.
vec3 soft(vec3 color) {
    const float b = 0.9190385;
    const float c = 0.7186597;
    float luma = dot(color, vec3(0.299, 0.587, 0.114));
    vec3 shaped = pow(color, vec3(1.05));
    vec3 toned = shaped / (shaped * b + c);
    float dark = smoothstep(0.1, 0.0, luma);
    toned = mix(toned, color, dark * 0.75);
    toned = mix(toned, vec3(1.0), smoothstep(0.0, 16.0, luma));
    // A little colour back over the whole range, as Complementary adds after its curve.
    float grey = dot(toned, vec3(0.299, 0.587, 0.114));
    return max(mix(vec3(grey), toned, 1.05 - dark * 0.3), 0.0);
}

// AgX, as fitted by Benjamin Wrensch: hues stay put and bright colours turn white instead of more saturated. punchy
// is his "punchy" look, applied before leaving AgX's space: more contrast and colour.
vec3 agx(vec3 x, bool punchy) {
    const mat3 inset = mat3(0.842479, 0.042328, 0.042376, 0.078434, 0.878469, 0.078434, 0.079224, 0.079166, 0.879143);
    const mat3 outset = mat3(1.196879, -0.052897, -0.052972, -0.098021, 1.151903, -0.098043, -0.099030, -0.098961, 1.151074);
    const float minEv = -12.47393;
    const float maxEv = 4.026069;
    x = clamp(log2(max(inset * x, 1e-10)), minEv, maxEv);
    x = (x - minEv) / (maxEv - minEv);
    vec3 x2 = x * x;
    vec3 x4 = x2 * x2;
    x = 15.5 * x4 * x2 - 40.14 * x4 * x + 31.96 * x4 - 6.868 * x2 * x + 0.4298 * x2 + 0.1191 * x - 0.00232;
    if (punchy) {
        x = pow(max(x, 0.0), vec3(1.35));
        float luma = dot(x, LUMA);
        x = luma + 1.4 * (x - luma);
    }
    // Back to linear light: grading and the sRGB step below expect it.
    return pow(clamp(outset * x, 0.0, 1.0), vec3(2.2));
}

// Khronos PBR Neutral: colours as they are up to the brightest, then only the brightest are bent and paled.
vec3 neutral(vec3 color) {
    const float startCompression = 0.8 - 0.04;
    const float desaturation = 0.15;
    float x = min(color.r, min(color.g, color.b));
    float offset = x < 0.08 ? x - 6.25 * x * x : 0.04;
    color -= offset;
    float peak = max(color.r, max(color.g, color.b));
    if (peak < startCompression) {
        return color;
    }
    const float d = 1.0 - startCompression;
    float newPeak = 1.0 - d * d / (peak + d - startCompression);
    color *= newPeak / peak;
    float g = 1.0 - 1.0 / (desaturation * (peak - newPeak) + 1.0);
    return mix(color, vec3(newPeak), g);
}

// White balance, as cameras do it: in the eye's own (LMS) colours, scaled so that a white lit by a warmer or colder
// light than daylight is white again. temperature above 0 warms the picture, tint above 0 turns it magenta.
vec3 whiteBalance(vec3 color, float temperature, float tint) {
    const mat3 toLms = mat3(0.390405, 0.549941, 0.00892632, 0.0708416, 0.963172, 0.00135775, 0.0231082, 0.128021, 0.936245);
    const mat3 fromLms = mat3(2.85847, -1.62879, -0.024891, -0.210182, 1.1582, 0.000324281, -0.041812, -0.118169, 1.06867);
    // Half the range cameras give: at the ends the picture is plainly orange or blue.
    float t1 = temperature * 5.0 / 6.0;
    float t2 = tint * 5.0 / 6.0;
    float x = 0.31271 - t1 * (t1 < 0.0 ? 0.1 : 0.05);
    float y = 2.87 * x - 3.0 * x * x - 0.27509507 + t2 * 0.05;
    vec3 xyz = vec3(x / y, 1.0, (1.0 - x - y) / y);
    vec3 lms = vec3(0.7328 * xyz.x + 0.4296 * xyz.y - 0.1624 * xyz.z, -0.7036 * xyz.x + 1.6975 * xyz.y + 0.0061 * xyz.z,
        0.0030 * xyz.x + 0.0136 * xyz.y + 0.9834 * xyz.z);
    vec3 scale = vec3(0.949237, 1.03542, 1.08728) / lms;
    // Row-major matrices: the vector on the left. Divided by what it does to white, it changes colour, not brightness.
    vec3 white = ((vec3(1.0) * toLms) * scale) * fromLms;
    return max(((color * toLms) * scale) * fromLms, 0.0) / max(dot(white, LUMA), 1e-3);
}

// A hue (degrees round the colour wheel) at full colour.
vec3 hue(float degrees) {
    return clamp(abs(mod(degrees / 60.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0);
}

// Split toning: shadows toward one hue and highlights toward another, each by its amount. The change has no
// brightness of its own, so it colours without lighting or darkening. balance moves where shadows end.
vec3 splitTone(vec3 color, vec4 split, float balance) {
    float luma = dot(color, LUMA);
    // On the display's scale, where "the shadows" are what looks dark.
    float shown = sqrt(luma);
    float shadow = 1.0 - smoothstep(0.0, 0.65 + balance, shown);
    float light = smoothstep(0.35 + balance, 1.0, shown);
    vec3 dark = hue(split.x);
    vec3 bright = hue(split.z);
    color *= 1.0 + (dark - dot(dark, LUMA)) * split.y * shadow + (bright - dot(bright, LUMA)) * split.w * light;
    return max(color, 0.0);
}

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef AFTERGLOW_PASS_BLOOM
    color += texture2D(bloom_sampler, texcoord).rgb * 0.12 * agBloomStrength;
#endif
    float exposure = 1.0;
    // The log2 brightness the eye has adapted to; without auto exposure, as bright as a lit day.
    float adapted = -1.0;
#ifdef AFTERGLOW_PASS_EXPOSURE
    vec2 meter = texture2D(exposure_sampler, vec2(0.5)).rg;
    exposure = meter.r > 0.0 ? meter.r : 1.0;
    adapted = meter.r > 0.0 ? meter.g : adapted;
#endif
    color *= exposure * exp2(agExposureBias);

    // Each step is skipped while it is set to do nothing: the same for every pixel, so the skip costs nothing.
    if (agColorMix.x != 0.0 || agColorMix.y != 0.0) {
        color = whiteBalance(color, agColorMix.x, agColorMix.y);
    }
    // Low light: in the dark the eye sees with its rods, which see no colour and see blue best. In a dim scene the
    // dim parts of the picture fade toward a cool grey; torches and lit windows keep their colour.
    float night = agFinish.y * (1.0 - smoothstep(-8.5, -5.0, adapted));
    if (night > 0.0) {
        float luma = dot(color, LUMA);
        float rods = night * (1.0 - smoothstep(0.02, 0.4, luma));
        vec3 cool = vec3(0.78, 0.96, 1.4);
        color = mix(color, luma * cool / dot(cool, LUMA), rods * 0.7);
    }
    // Contrast around mid grey, on brightness so colours keep their ratios: shade goes deeper, light brighter.
    float lin = dot(color, LUMA);
    // Soft has its own gentle contrast; the others get a little more.
    float k = (agTonemap > 3.5 ? 1.0 : 1.08) + agColorMix.z;
    color *= min(pow(max(lin, 1e-6) / 0.18, k - 1.0), 8.0);

    if (agTonemap < 0.5) {
        color = acesFit(color);
    } else if (agTonemap < 1.5) {
        color = agx(color * 1.4, false);
        // AgX washes bright colours toward white by design: give some colour back, most of it to the bright parts.
        float toned = dot(color, LUMA);
        color = mix(vec3(toned), color, 1.04 + 0.12 * smoothstep(0.35, 0.9, toned));
    } else if (agTonemap < 2.5) {
        color = agx(color * 1.4, true);
    } else if (agTonemap < 3.5) {
        color = neutral(color * 0.9);
    } else {
        color = soft(color);
    }
    color = clamp(color, 0.0, 1.0);

    // Grading: lift, gamma, gain (agToneMix.xyz), then split toning, saturation and vibrance.
    color = pow(max(color * agToneMix.z + agToneMix.x * (1.0 - color), 0.0), vec3(1.0 / agToneMix.y));
    if (agSplit.y > 0.0 || agSplit.w > 0.0) {
        color = splitTone(color, agSplit, agFinish.x);
    }
    if (agLookSplit.y > 0.0 || agLookSplit.w > 0.0) {
        color = splitTone(color, agLookSplit, agFinish.x);
    }
    float luma = dot(color, LUMA);
    // Vibrance raises the colour of what has little and leaves what is already colourful alone.
    float chroma = max(color.r, max(color.g, color.b)) - min(color.r, min(color.g, color.b));
    float vivid = 1.0 + agColorMix.w * (1.0 - smoothstep(0.0, 0.6, chroma / max(luma + 0.1, 0.1)));
    color = max(mix(vec3(luma), color, agToneMix.w * vivid), 0.0);

    // A lens's natural falloff, round however wide the window is.
    vec2 centred = (texcoord - 0.5) * vec2(viewWidth / max(viewHeight, 1.0), 1.0) * 0.82;
    float falloff = 1.0 / (1.0 + dot(centred, centred));
    color *= mix(1.0, falloff * falloff, agVignette);
    // To the screen as a plain 2.2 power, as monitors show it: the sRGB curve's straight foot crushes the deepest shade.
    color = pow(clamp(color, 0.0, 1.0), vec3(1.0 / 2.2));
    // Dither against banding: interleaved gradient noise, which leaves no clumps a hash would.
    float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    color += (noise - 0.5) / 255.0;
    gl_FragColor = vec4(color, 1.0);
}
