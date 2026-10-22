// The G-buffer of solid geometry, lit later by deferred. The program defines VERTEX or FRAGMENT, and TERRAIN for
// terrain, before including this.
#include "/lib/settings.glsl"
#include "/lib/materials.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"

varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 normal;
varying float material;
#ifndef TERRAIN
// The hurt and creeper flashes, as the game's overlay texture gives them: a colour and how much of it to mix in.
varying vec4 overlay;
#endif

#ifdef VERTEX
#ifdef TERRAIN
attribute vec4 mc_Entity;
attribute vec2 mc_midTexCoord;
#endif

void main() {
    texcoord = gl_MultiTexCoord0.xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    normal = normalize(gl_NormalMatrix * gl_Normal);
    material = 0.0;
    vec4 viewPos = gl_ModelViewMatrix * gl_Vertex;
#ifndef TERRAIN
    vec2 o = gl_MultiTexCoord2.xy;
    overlay = o.y < 8.0 ? vec4(1.0, 0.0, 0.0, 0.3) : vec4(1.0, 1.0, 1.0, o.x / 15.0 * 0.75);
#endif
#ifdef TERRAIN
    float id = mc_Entity.x - 10000.0;
    if (id > 0.5) {
        material = id;
    }
#ifdef WAVING_PLANTS
    bool top = gl_MultiTexCoord0.y < mc_midTexCoord.y;
    // How far up the plant the vertex is, in plant heights: the sway grows with it. The upper half of a two-block
    // plant starts where its lower half's top ends, so the two halves move together at the seam.
    float sway = 0.0;
    if (material == float(MAT_PLANT)) {
        sway = top ? 1.0 : 0.0;
    } else if (material == float(MAT_PLANT_UPPER)) {
        sway = top ? 2.0 : 1.0;
    } else if (material == float(MAT_LEAVES)) {
        sway = 1.0;
    }
    if (sway > 0.0) {
        vec4 world = gbufferModelViewInverse * viewPos;
        vec3 p = world.xyz + cameraPosition;
        float t = frameTimeCounter * 1.6;
        float strength = (material == float(MAT_LEAVES) ? 0.02 : 0.06) * sway;
        world.x += sin(t + p.x * 0.7 + p.z * 0.3) * strength * (1.0 + rainStrength) * agPlantSway;
        world.z += cos(t * 0.8 + p.z * 0.6 + p.x * 0.2) * strength * (1.0 + rainStrength) * agPlantSway;
        viewPos = gbufferModelView * world;
    }
#endif
#endif
    gl_Position = gl_ProjectionMatrix * viewPos;
}
#endif

#ifdef FRAGMENT
uniform sampler2D gtexture;

/* DRAWBUFFERS:012 */
void main() {
    vec4 albedo = texture2D(gtexture, texcoord) * tint;
    if (albedo.a < 0.1) {
        discard;
    }
#ifndef TERRAIN
    albedo.rgb = mix(albedo.rgb, overlay.rgb, overlay.a);
#endif
    vec2 light = lightLevels(lmcoord);
    // The material reaches here interpolated across the face, and a constant 3.0 can arrive as 2.9999998: compared
    // as it comes, scattered pixels of a block would miss their material (specks and streaks of unlit texels on
    // glowing blocks and plants). Rounded first, every pixel gets it.
    float id = floor(material + 0.5);
    float sss = id == float(MAT_PLANT) || id == float(MAT_PLANT_UPPER) || id == float(MAT_LEAVES) ? 1.0 : 0.0;
    // Only the bright texels of a light glow: a torch's flame, not its stick; a lantern's light, not its frame. The
    // ramp is wide, so neighbouring texels of a glowing block do not jump between dark and bright.
    float brightest = max(albedo.r, max(albedo.g, albedo.b));
    float emission = 0.0;
    if (isLightId(int(id))) {
        emission = smoothstep(0.3, 1.0, brightest);
    } else if (isFaintLightId(int(id))) {
        emission = smoothstep(0.5, 1.0, brightest) * 0.2;
    }
    // Textures are sRGB; lighting works in linear light, and final goes back to sRGB.
    gl_FragData[0] = vec4(pow(albedo.rgb, vec3(2.2)), 1.0);
    gl_FragData[1] = vec4(encodeNormal(normalize(normal)), light);
    gl_FragData[2] = vec4(id / 255.0, emission, sss, 1.0);
}
#endif
