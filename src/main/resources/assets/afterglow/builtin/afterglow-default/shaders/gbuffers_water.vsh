#version 120
#include "/lib/settings.glsl"
#include "/lib/materials.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/lighting.glsl"
#include "/lib/clouds/common.glsl"
attribute vec4 mc_Entity;
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 viewPos;
varying vec3 worldPos;
varying vec3 worldNormal;
varying float isWater;
varying float isGlass;
varying vec3 waterDirect;
varying vec3 waterSkyAmb;
varying vec3 waterCloudBase;

void main() {
    texcoord = gl_MultiTexCoord0.xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    isWater = mc_Entity.x - 10000.0 == float(MAT_WATER) ? 1.0 : 0.0;
    isGlass = isGlassId(int(mc_Entity.x + 0.5) - 10000) ? 1.0 : 0.0;
    waterDirect = directLight();
    waterSkyAmb = skyAmbient();
    waterCloudBase = cloudBaseLightWith(waterSkyAmb) * agCloudTint;
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    vec4 world = gbufferModelViewInverse * view;
    worldPos = world.xyz + cameraPosition;
    worldNormal = mat3(gbufferModelViewInverse) * normalize(gl_NormalMatrix * gl_Normal);
    viewPos = view.xyz;
    gl_Position = gl_ProjectionMatrix * view;
}
