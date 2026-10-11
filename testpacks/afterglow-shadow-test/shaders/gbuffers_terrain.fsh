#version 120
// Terrain lit by the shadow map: full light where nothing is in the way, the caster's colour under
// translucent blocks, and a third of the light where an opaque block is in the way.
uniform sampler2D texture;
uniform sampler2DShadow shadowtex0;
uniform sampler2DShadow shadowtex1;
uniform sampler2D shadowcolor0;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 shadowPos;

/* DRAWBUFFERS:0 */
void main() {
    vec4 albedo = texture2D(texture, texcoord) * tint;
    vec3 p = vec3(shadowPos.xy, shadowPos.z - 0.0015);
    float all = shadow2D(shadowtex0, p).x;
    float opaque = shadow2D(shadowtex1, p).x;
    vec3 through = texture2D(shadowcolor0, shadowPos.xy).rgb;
    vec3 light = mix(vec3(0.33), mix(through, vec3(1.0), all), opaque);
    gl_FragData[0] = vec4(albedo.rgb * light, albedo.a);
}
