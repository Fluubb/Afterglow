#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/sky.glsl"
varying vec3 viewPos;
varying vec4 tint;

/* DRAWBUFFERS:0 */
void main() {
    // Stars are drawn by this program too, as small bright quads with an alpha above zero and a grey tint.
    bool star = tint.r == tint.g && tint.g == tint.b && tint.a > 0.0 && tint.r > 0.25;
    vec3 dir = normalize(viewPos);
    vec3 sky = skyColor(dir) * agSkyStrength;
#if !defined NETHER && !defined END
    // A round sun about two degrees across, in place of the game's square one, a little darker at its rim.
    float toSun = dot(dir, normalize(sunPosition));
    float disc = smoothstep(0.99925, 0.99945, toSun);
    float rim = 0.6 + 0.4 * smoothstep(0.99925, 0.9999, toSun);
    sky += sunDiscColor() * disc * rim;
#endif
    gl_FragData[0] = vec4(star ? tint.rgb * (1.0 - dayAmount()) : sky, 1.0);
}
