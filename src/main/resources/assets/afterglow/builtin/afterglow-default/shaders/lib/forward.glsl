// Geometry lit where it is drawn: textured, and by fallback the hand, particles, weather, clouds and glint; and with
// ENTITY defined, entities drawn after the deferred passes have lit the rest (the game draws the player seen in third
// person, and other see-through entities, with the translucent geometry). The program defines VERTEX or FRAGMENT
// before including this.
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"

varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 normal;
varying vec3 viewPos;
#ifdef ENTITY
// The hurt and creeper flashes, as lib/opaque.glsl takes them.
varying vec4 overlay;
#endif

#ifdef VERTEX
void main() {
    texcoord = gl_MultiTexCoord0.xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    normal = normalize(gl_NormalMatrix * gl_Normal);
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    viewPos = view.xyz;
#ifdef ENTITY
    vec2 o = gl_MultiTexCoord2.xy;
    overlay = o.y < 8.0 ? vec4(1.0, 0.0, 0.0, 0.3) : vec4(1.0, 1.0, 1.0, o.x / 15.0 * 0.75);
#endif
    gl_Position = gl_ProjectionMatrix * view;
}
#endif

#ifdef FRAGMENT
uniform sampler2D gtexture;
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"

// colortex2 is blended in proportion to what is drawn here (shaders.properties sets its factors): its material fades
// out under it, so composite does not take the hand or a particle in front of water for the water, and its alpha
// (deferred's "light me" mark) goes, so deferred never lights it a second time.
/* DRAWBUFFERS:02 */
void main() {
    vec4 albedo = texture2D(gtexture, texcoord) * tint;
#ifdef ENTITY
    if (albedo.a < 0.1) {
        discard;
    }
    albedo.rgb = mix(albedo.rgb, overlay.rgb, overlay.a);
    // Entities are solid: lit by the way they face, with nothing shining through them.
    const float sss = 0.0;
#else
    if (albedo.a < 0.004) {
        discard;
    }
    const float sss = 0.5;
#endif
    vec3 n = length(normal) > 0.01 ? normalize(normal) : normalize(upPosition);
    vec3 color = shade(pow(albedo.rgb, vec3(2.2)), viewPos, n, lightLevels(lmcoord), sss, 0.0);
    gl_FragData[0] = vec4(applyFog(color, viewPos, lightLevels(lmcoord).y), albedo.a);
    gl_FragData[1] = vec4(0.0, 0.0, 0.0, albedo.a);
}
#endif
