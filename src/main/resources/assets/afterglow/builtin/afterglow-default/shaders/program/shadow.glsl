uniform sampler2D gtexture;
varying vec2 texcoord;
varying vec4 tint;
varying float isWater;
varying vec4 glassFilter;

void main() {
    if (isWater > 0.5) {
        discard;
    }
    vec4 c = texture2D(gtexture, texcoord) * tint;
    if (c.a < 0.1) {
        discard;
    }
    // shadowcolor0 holds what a translucent caster lets through of the sun, gamma-encoded, and an alpha below 0.9
    // marking it as one (lib/lighting.glsl). Stained glass lets through the colour of its table, the same as torchlight
    // through it, whatever its texture's alpha; anything else (ice, glass) as much of its colour as its alpha says.
    if (glassFilter.a > 0.5) {
        c = vec4(pow(glassFilter.rgb, vec3(1.0 / 2.2)), 0.5);
    } else if (c.a < 0.9) {
        c.rgb = pow(mix(vec3(1.0), pow(c.rgb, vec3(2.2)), c.a), vec3(1.0 / 2.2));
    }
    gl_FragData[0] = c;
}
