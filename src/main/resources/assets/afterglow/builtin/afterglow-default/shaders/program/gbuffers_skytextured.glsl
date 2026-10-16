#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
uniform sampler2D gtexture;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 viewPos;

/* DRAWBUFFERS:0 */
void main() {
#if !defined NETHER && !defined END
    // The game's square sun is left out: gbuffers_skybasic draws a round one with its glow in its place.
    if (dot(normalize(viewPos), normalize(sunPosition)) > 0.9) {
        discard;
    }
#endif
    vec4 c = texture2D(gtexture, texcoord) * tint;
    gl_FragData[0] = vec4(pow(c.rgb, vec3(2.2)) * 2.5, c.a);
}
