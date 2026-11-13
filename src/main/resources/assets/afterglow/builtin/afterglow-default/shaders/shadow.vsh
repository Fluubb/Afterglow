#version 430 compatibility
#include "/lib/settings.glsl"
#include "/lib/materials.glsl"
#include "/lib/distort.glsl"
#define VOXEL_WRITER
#include "/lib/voxels.glsl"
attribute vec4 mc_Entity;
varying vec2 texcoord;
varying vec4 tint;
varying float isWater;
// A stained or tinted glass block's colour from the pack's table (lib/materials.glsl) in rgb, and 1 in alpha; 0 for
// anything else.
varying vec4 glassFilter;

#ifdef WORLD_REFLECTIONS
attribute vec4 mc_midTexCoord;
attribute vec3 at_midBlock;
uniform int renderStage;
uniform mat4 shadowModelViewInverse;
uniform sampler2D gtexture;

// Puts the face this vertex belongs to into the copy of the world (lib/voxels.glsl), with its block. Only terrain,
// and only faces on the outside of their block's cell: a torch, a flower or the top of a slab has no face there and
// stays out, so a ray passes them by rather than meeting a whole cube. Water, plants and glass stay out too.
void storeVoxel(int material) {
    if (renderStage != MC_RENDER_STAGE_TERRAIN_SOLID && renderStage != MC_RENDER_STAGE_TERRAIN_CUTOUT
            && renderStage != MC_RENDER_STAGE_TERRAIN_CUTOUT_MIPPED) {
        return;
    }
    if (material == MAT_PLANT || material == MAT_WATER || material == MAT_PLANT_UPPER || isGlassId(material)) {
        return;
    }
    // All four vertices of a quad share the same cell and face; keep only one corner.
    vec2 uvOffset = gl_MultiTexCoord0.xy - mc_midTexCoord.xy;
    if (uvOffset.x >= 0.0 || uvOffset.y >= 0.0) {
        return;
    }
    // Terrain is drawn with its axes along the world's: the model normal is the world normal.
    ivec3 normal = ivec3(round(gl_Normal));
    vec3 toCentre = at_midBlock / 64.0;
    if (abs(dot(toCentre, vec3(normal))) < 0.45) {
        return;
    }
    vec3 centreView = mat3(gl_ModelViewMatrix) * (gl_Vertex.xyz + toCentre) + gl_ModelViewMatrix[3].xyz;
    vec3 centre = mat3(shadowModelViewInverse) * centreView + shadowModelViewInverse[3].xyz;
    ivec3 cell = voxelOf(centre);
    if (!inVolume(cell)) {
        return;
    }
    // A grass block's side is drawn twice on the same face: the side, then a tinted overlay that is see-through but
    // for its fringe. Only one can be the face's record, and it must be the side, as Complementary keeps it: an overlay
    // is told by the middle of its tile being clear. Leaves are see-through in places by nature and stay.
    if (material != MAT_LEAVES && textureLod(gtexture, mc_midTexCoord.xy, 0.0).a < 0.5) {
        return;
    }
    vec2 halfTile = abs(uvOffset);
    VoxelFace face = VoxelFace(mc_midTexCoord.xy - halfTile, halfTile * 2.0, gl_Color.rgb,
        (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy);
    imageStore(voxel_img, cell, uvec4(uint(material + 1), 0u, 0u, 0u));
    imageStore(voxel_lod_img, cell / 4, uvec4(1u, 0u, 0u, 0u));
    voxelFaces.faces[faceIndex(cell, normal)] = packFace(face);
}
#endif

void main() {
    gl_Position = ftransform();
    gl_Position.xy = distortShadow(gl_Position.xy);
    gl_Position.z *= SHADOW_Z_SCALE;
    texcoord = gl_MultiTexCoord0.xy;
    tint = gl_Color;
    isWater = mc_Entity.x - 10000.0 == float(MAT_WATER) ? 1.0 : 0.0;
    int glass = int(mc_Entity.x + 0.5) - 10000;
    glassFilter = glass >= GLASS_FIRST && glass <= GLASS_TINTED ? vec4(glassColor(glass), 1.0) : vec4(0.0);
#ifdef WORLD_REFLECTIONS
    // Blocks the pack names have mc_Entity.x = 10000 + their material id; the rest are ordinary solid blocks (0).
    storeVoxel(max(int(mc_Entity.x + 0.5) - 10000, 0));
#endif
}
