#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
uniform sampler2D gtexture;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 viewPos;
varying vec2 quadPos;

/* DRAWBUFFERS:0 */
void main() {
#if !defined NETHER && !defined END
    // The game's square sun is left out: gbuffers_skybasic draws a round one with its glow in its place. The game
    // draws it on its own path, without the pack's sunPathRotation, 25 degrees from the pack's sun: anything this
    // program draws in the sun's half of the sky is it (the moon is in the other half).
    if (dot(normalize(viewPos), normalize(sunPosition)) > 0.5) {
        discard;
    }
#endif
    vec4 texel = texture2D(gtexture, texcoord);
#if !defined NETHER && !defined END
    // The game's moon sprites carry a soft blue glow round the moon itself (the middle 8 of their 32 texels), no
    // brighter than 40 in 255. Made linear, brightened and then raised by the night's exposure, it showed as a
    // large square haze round the moon, clearest against the dusk sky. Only the moon is kept: the glow's texels,
    // outside the middle quarter of the quad, are dropped unless bright (a resource pack's larger moon).
    if (max(abs(quadPos.x), abs(quadPos.y)) > 0.25 && max(texel.r, max(texel.g, texel.b)) < 0.2) {
        discard;
    }
#endif
    vec4 c = texel * tint;
    gl_FragData[0] = vec4(pow(c.rgb, vec3(2.2)) * 2.5, c.a);
}
