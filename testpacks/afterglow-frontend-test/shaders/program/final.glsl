#include "/lib/settings.glsl"
uniform sampler2D colortex0;
varying vec2 texcoord;

// Never live: SHADOWS_ON is defined nowhere. If this branch were read, the pack would be rejected
// for its shadow sampler, and if it were compiled it would fail on the undeclared name.
#if defined SHADOWS_ON && TINT_STRENGTH > 5
uniform sampler2DShadow shadowtex1;
#endif

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef OVERWORLD
    vec3 tint = vec3(0.2, 1.0, 0.2);
#elif defined NETHER
    vec3 tint = vec3(1.0, 0.2, 0.2);
#else
    vec3 tint = vec3(0.2, 0.2, 1.0);
#endif
#if defined SHADOWS_ON && TINT_STRENGTH > 5
    color *= shadow2D(shadowtex1, vec3(texcoord, 0.5)).r + notDeclaredAnywhere;
#endif
    color = mix(color, color * tint, float(TINT_STRENGTH) / 3.0);
#ifdef INVERT
    color = 1.0 - color;
#endif
    gl_FragColor = vec4(color, 1.0);
}
