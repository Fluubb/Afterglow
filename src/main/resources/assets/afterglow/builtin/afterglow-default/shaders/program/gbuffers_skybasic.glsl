#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/sky.glsl"
#if CLOUDS != 0
#include "/lib/weather/high.glsl"
#endif
varying vec3 viewPos;
varying vec4 tint;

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
    sky += sunDiscColor() * sunShape(dir);
    // The game's own stars are hidden: they show the sky, and Afterglow's star field is drawn over all of it. Only
    // above the horizon: below it the land hides them.
    if (dot(dir, normalize(upPosition)) > -0.05) {
        sky += starField(dir);
    }
#if CLOUDS != 0
    // The day's high cloud over the sky, the sun and the stars (lib/weather/high.glsl); the other clouds go over it.
    vec4 high = highCloud(dir);
    sky = sky * (1.0 - high.a) + high.rgb;
#endif
    gl_FragData[0] = vec4(sky, 1.0);
#else
    gl_FragData[0] = vec4(star ? tint.rgb : sky, 1.0);
#endif
}
