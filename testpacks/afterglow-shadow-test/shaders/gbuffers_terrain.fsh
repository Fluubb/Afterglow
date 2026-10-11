#version 120
// Terrain lit by the shadow map: full light where nothing is in the way, the caster's colour under
// translucent blocks, and a third of the light where an opaque block is in the way.
// The left half of the screen finds its place in the map from the vertex position; the right half rebuilds
// the position from gl_FragCoord, as published packs do. The two halves must join without a seam.
uniform sampler2D texture;
uniform sampler2DShadow shadowtex0;
uniform sampler2DShadow shadowtex1;
uniform sampler2D shadowcolor0;
uniform mat4 gbufferProjectionInverse;
uniform mat4 gbufferModelViewInverse;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;
uniform float viewWidth;
uniform float viewHeight;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 shadowPos;

vec3 shadowPosFromFragCoord() {
    vec3 screen = vec3(gl_FragCoord.xy / vec2(viewWidth, viewHeight), gl_FragCoord.z);
    vec4 view = gbufferProjectionInverse * vec4(screen * 2.0 - 1.0, 1.0);
    view /= view.w;
    vec4 world = gbufferModelViewInverse * view;
    vec4 clip = shadowProjection * (shadowModelView * world);
    return clip.xyz * 0.5 + 0.5;
}

/* DRAWBUFFERS:0 */
void main() {
    vec4 albedo = texture2D(texture, texcoord) * tint;
    vec3 where = gl_FragCoord.x > viewWidth * 0.5 ? shadowPosFromFragCoord() : shadowPos;
    vec3 p = vec3(where.xy, where.z - 0.0015);
    float all = shadow2D(shadowtex0, p).x;
    float opaque = shadow2D(shadowtex1, p).x;
    vec3 through = texture2D(shadowcolor0, where.xy).rgb;
    vec3 light = mix(vec3(0.33), mix(through, vec3(1.0), all), opaque);
    gl_FragData[0] = vec4(albedo.rgb * light, albedo.a);
}
