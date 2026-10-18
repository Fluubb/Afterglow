#ifndef VOXELS_GLSL
#define VOXELS_GLSL
// The copy of the world that world reflections trace (after Complementary Reimagined's world-space reflections). The
// shadow pass builds it again every frame from the blocks it draws around the camera:
//   voxel_img      one cell per block: the block's material id + 1, 0 where the cell is empty;
//   voxel_lod_img  one cell per 4x4x4 blocks: 1 where anything is, so a ray can skip empty space quickly;
//   buffer 0       per face of a cell (a face two cells share is one record): the face's texture tile in the block
//                  atlas, its tint and its light, packed by packFace.
// The cells are whole blocks, centred on the block the camera is in, so the copy stays put on the world as the camera
// moves. Defined only with WORLD_REFLECTIONS (lib/settings.glsl). Needs GLSL 430 (images and storage buffers): the
// shadow vertex program and the overworld's composite are written for it.
#ifdef WORLD_REFLECTIONS
uniform vec3 cameraPositionFract;

const ivec3 VOXEL_SIZE = ivec3(WORLD_REFLECTION_RANGE, 64, WORLD_REFLECTION_RANGE);

#ifdef VOXEL_WRITER
writeonly uniform uimage3D voxel_img;
writeonly uniform uimage3D voxel_lod_img;
layout(std430, binding = 0) buffer VoxelFaces {
    uvec4 faces[];
} voxelFaces;
#else
uniform usampler3D voxel_sampler;
uniform usampler3D voxel_lod_sampler;
layout(std430, binding = 0) readonly buffer VoxelFaces {
    uvec4 faces[];
} voxelFaces;
#endif

// The cell of a point given relative to the camera.
ivec3 voxelOf(vec3 playerPos) {
    return ivec3(floor(playerPos + cameraPositionFract)) + VOXEL_SIZE / 2;
}

bool inVolume(ivec3 cell) {
    return all(greaterThanEqual(cell, ivec3(0))) && all(lessThan(cell, VOXEL_SIZE));
}

// Where the record of a cell's face is kept, normal an axis (one component +-1). Faces across x come first, then
// across y, then across z; along each axis the cells have one more face than they have cells, and a face two
// neighbouring cells share is the same record, so a ray reaching it from either side finds it.
int faceIndex(ivec3 cell, ivec3 normal) {
    const ivec3 S = VOXEL_SIZE;
    const int ACROSS_Y = (S.x + 1) * S.y * S.z;
    const int ACROSS_Z = ACROSS_Y + S.x * (S.y + 1) * S.z;
    if (normal.x != 0) {
        return cell.x + max(normal.x, 0) + (S.x + 1) * (cell.y + S.y * cell.z);
    }
    if (normal.y != 0) {
        return ACROSS_Y + cell.y + max(normal.y, 0) + (S.y + 1) * (cell.x + S.x * cell.z);
    }
    return ACROSS_Z + cell.z + max(normal.z, 0) + (S.z + 1) * (cell.x + S.x * cell.y);
}

// A face as the shadow pass saw it: its texture tile in the atlas (corner with the smallest coordinates, and size),
// the vertex tint, and the block and sky light (lmcoord). A tile size of 0 means there is no record.
struct VoxelFace {
    vec2 tileOrigin;
    vec2 tileSize;
    vec3 tint;
    vec2 light;
};

uvec4 packFace(VoxelFace f) {
    return uvec4(packUnorm2x16(f.tileOrigin), packUnorm2x16(f.tileSize), packUnorm4x8(vec4(f.tint, 0.0)),
        packUnorm2x16(f.light));
}

VoxelFace unpackFace(uvec4 d) {
    return VoxelFace(unpackUnorm2x16(d.x), unpackUnorm2x16(d.y), unpackUnorm4x8(d.z).rgb, unpackUnorm2x16(d.w));
}
#endif
#endif
