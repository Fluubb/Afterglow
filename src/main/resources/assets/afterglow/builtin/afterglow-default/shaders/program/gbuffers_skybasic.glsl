#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/sky.glsl"
#if SUN_SHAPE == 2 && !defined NETHER && !defined END
// The game's own sun texture (customTexture in shaders.properties): an 8-texel square inside a dim stepped glow.
uniform sampler2D afterglowSun;
#endif
varying vec3 viewPos;
varying vec4 tint;

#if SUN_SHAPE == 2 && !defined NETHER && !defined END
// The Vanilla+ sun: the game's own texture at the game's own size, always upright (its sides level with the
// horizon, whatever the tilt of the sun's path), with very wide soft square bands of glow spreading round it and a
// faint four-pointed glint along its sides. A colour to multiply the sun's own colour by.
vec3 vanillaSun(vec3 viewDir) {
    vec3 w = mat3(gbufferModelViewInverse) * viewDir;
    vec3 sunW = normalize(mat3(gbufferModelViewInverse) * sunPosition);
    float facing = dot(w, sunW);
    if (facing <= 0.0) {
        return vec3(0.0);
    }
    // Upright: one side level, the other square to it. Straight overhead (where level has no meaning) it keeps east.
    vec3 level = cross(sunW, vec3(0.0, 1.0, 0.0));
    level = length(level) > 0.02 ? normalize(level) : vec3(0.0, 0.0, 1.0);
    vec3 rise = cross(level, sunW);
    // Where the view meets the plane facing the sun, in the square's two directions; the game's sun is a quad 30
    // blocks either side of centre at 100 blocks away, so 0.3 either side here.
    vec2 t = vec2(dot(w, level), dot(w, rise)) / facing;
    vec3 sun = vec3(0.0);
    vec2 uv = t / 0.6 + 0.5;
    if (all(greaterThanEqual(uv, vec2(0.0))) && all(lessThanEqual(uv, vec2(1.0)))) {
        // Dimmer than the other shapes' cores, so the picture's tone curve keeps the texture's yellow rim and stepped
        // glow instead of clipping it all to white.
        sun = pow(texture2D(afterglowSun, uv).rgb, vec3(2.2)) * 0.08;
    }
    // Very wide square bands of glow, each wider and fainter, soft edged, out to some three times the texture's size.
    float edge = max(abs(t.x), abs(t.y));
    float bands = 0.009 * (1.0 - smoothstep(0.22, 0.55, edge))
        + 0.0045 * (1.0 - smoothstep(0.55, 0.95, edge))
        + 0.0018 * (1.0 - smoothstep(0.95, 1.5, edge));
    // A faint glint along the square's two sides, fading out along its length.
    float glint = exp(-abs(t.y) / 0.004) * exp(-abs(t.x) / 0.3) + exp(-abs(t.x) / 0.004) * exp(-abs(t.y) / 0.3);
    // Glow and glint stronger while the sun is low, where the golden hour's own glow round it would swallow them.
    float low = 1.0 + 1.5 * goldenHour();
    return sun + vec3(bands * low + glint * 0.008 * low);
}
#endif

/* DRAWBUFFERS:0 */
void main() {
    // Stars are drawn by this program too, as small bright quads with an alpha above zero and a grey tint.
    // The game's dark sheet below the horizon, seen from high up, is grey too; but no star is ever below the
    // horizon, so a grey there is that sheet, and shows the sky like the rest.
    vec3 dir = normalize(viewPos);
    bool star = tint.r == tint.g && tint.g == tint.b && tint.a > 0.0 && tint.r > 0.25
        && dot(dir, normalize(upPosition)) > 0.0;
    vec3 sky = skyColor(dir) * agSkyStrength;
#if !defined NETHER && !defined END
    // Afterglow's sun, in place of the game's (which the tilted path leaves in the wrong place).
#if SUN_SHAPE == 2
    sky += sunDiscColor() * vanillaSun(dir);
#else
    sky += sunDiscColor() * sunCover(dir);
#endif
    // The game's own stars are hidden: they show the sky, and Afterglow's star field is drawn over all of it. Only
    // above the horizon: below it the land hides them.
    if (dot(dir, normalize(upPosition)) > -0.05) {
        sky += starField(dir);
    }
    gl_FragData[0] = vec4(sky, 1.0);
#else
    gl_FragData[0] = vec4(star ? tint.rgb : sky, 1.0);
#endif
}
