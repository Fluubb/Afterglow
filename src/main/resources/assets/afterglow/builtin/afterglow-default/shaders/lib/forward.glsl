// Geometry lit where it is drawn: textured, and by fallback the hand, particles, weather, clouds and glint. The
// program defines VERTEX or FRAGMENT before including this.
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"

varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 normal;
varying vec3 viewPos;

#ifdef VERTEX
void main() {
    texcoord = gl_MultiTexCoord0.xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    normal = normalize(gl_NormalMatrix * gl_Normal);
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    viewPos = view.xyz;
    gl_Position = gl_ProjectionMatrix * view;
}
#endif

#ifdef FRAGMENT
uniform sampler2D gtexture;
#ifdef SHADOWS
uniform sampler2D shadowtex0;
#endif
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"

/* DRAWBUFFERS:0 */
void main() {
    vec4 albedo = texture2D(gtexture, texcoord) * tint;
    if (albedo.a < 0.004) {
        discard;
    }
    vec3 n = length(normal) > 0.01 ? normalize(normal) : normalize(upPosition);
    vec3 color = shade(pow(albedo.rgb, vec3(2.2)), viewPos, n, lightLevels(lmcoord), 0.5, 0.0);
    gl_FragData[0] = vec4(applyFog(color, viewPos), albedo.a);
}
#endif
