#version 120
// Terrain shaded by the pack, reading two textures a gbuffer program could not read before slice 6:
// the pack's noise texture, and a pack texture that stands in for colortex4 in gbuffer programs.
uniform sampler2D texture;
uniform sampler2D noisetex;
uniform sampler2D colortex4;
varying vec2 texcoord;
varying vec4 tint;

/* DRAWBUFFERS:0 */
void main() {
    vec4 albedo = texture2D(texture, texcoord) * tint;
    float grain = texture2D(noisetex, gl_FragCoord.xy / 64.0).r;
    vec3 stripes = texture2D(colortex4, gl_FragCoord.xy / 128.0).rgb;
    vec3 color = albedo.rgb * (0.4 + 0.6 * grain);
    gl_FragData[0] = vec4(mix(color, color * stripes, 0.5), albedo.a);
}
