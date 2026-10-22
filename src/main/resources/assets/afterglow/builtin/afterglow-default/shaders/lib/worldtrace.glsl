#ifndef WORLDTRACE_GLSL
#define WORLDTRACE_GLSL
// World reflections: a reflected ray followed through the copy of the world the shadow pass builds (lib/voxels.glsl),
// after Complementary Reimagined's world-space reflections. It reaches blocks the screen does not show, textured from
// the block atlas and lit as the pack lights blocks, so the reflection goes on where screen reflections stop.
// Needs lib/uniforms.glsl and lib/lighting.glsl; defined only with WORLD_REFLECTIONS.
#ifdef WORLD_REFLECTIONS
#include "/lib/voxels.glsl"
#include "/lib/materials.glsl"
#include "/lib/fog.glsl"

uniform sampler2D blockAtlas;

// How far along the ray the last hit of worldReflection lay, in blocks (very far when it met nothing).
float worldReflectionDistance = 1e9;

bool voxelEmpty(ivec3 cell) {
    return !inVolume(cell) || texelFetch(voxel_sampler, cell, 0).r == 0u;
}

// How far from the camera the copy is filled: its half width, but never past the shadow map, which it is built from.
float worldReach() {
    return min(float(VOXEL_SIZE.x) * 0.5, shadowDistance);
}

// What the ray from viewPos (a point on the reflecting surface, view space) along viewDir (view space, unit length)
// meets in the copy: rgb lit and fogged as colortex0 holds the scene at composite, a how much of it shows (0 where the
// ray meets nothing, fading to 0 toward the edge of the copy).
vec4 worldReflection(vec3 viewPos, vec3 viewDir) {
    worldReflectionDistance = 1e9;
    vec3 dir = mat3(gbufferModelViewInverse) * viewDir;
    vec3 toVoxel = cameraPositionFract + vec3(VOXEL_SIZE / 2);
    // In cell units: one unit a block, cell (0, 0, 0) the volume's corner.
    vec3 origin = (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz + toVoxel + dir * 0.05;
    // Never 0: a ray along a plane of cells still steps one way, and never reaches that axis's next boundary.
    vec3 dirSign = vec3(greaterThanEqual(dir, vec3(0.0))) * 2.0 - 1.0;
    vec3 invDir = dirSign / max(abs(dir), vec3(1e-6));
    vec3 tDelta = abs(invDir);
    float reach = worldReach();
    float t = 0.0;
    ivec3 cell = ivec3(floor(origin));
    vec3 tNext = ((vec3(cell) + max(dirSign, 0.0)) - origin) * invDir;
    int axis = -1;
    // Whether the ray reached this cell from an open one (or through the clear part of a leaf). A face between two
    // stored cells is never drawn, so its record is left over from another frame and another place: such faces are
    // passed by. The cell the ray starts in counts as where it came from.
    bool cameFromOpen = voxelEmpty(cell);
    for (int i = 0; i < 256; i++) {
        if (!inVolume(cell)) {
            return vec4(0.0);
        }
        if (texelFetch(voxel_lod_sampler, cell / 4, 0).r == 0u) {
            // Nothing in this 4x4x4 block: go straight to where the ray leaves it.
            vec3 block = vec3(cell / 4) * 4.0;
            vec3 tLeave = ((block + max(dirSign, 0.0) * 4.0) - origin) * invDir;
            float tOut = min(tLeave.x, min(tLeave.y, tLeave.z));
            axis = tOut == tLeave.x ? 0 : tOut == tLeave.y ? 1 : 2;
            t = tOut;
            cell = ivec3(floor(origin + dir * (t + 1e-3)));
            tNext = ((vec3(cell) + max(dirSign, 0.0)) - origin) * invDir;
            cameFromOpen = true;
            if (length((origin + dir * t - toVoxel).xz) > reach) {
                return vec4(0.0);
            }
            continue;
        }
        uint stored = axis < 0 ? 0u : texelFetch(voxel_sampler, cell, 0).r;
        bool openHere = axis < 0 ? cameFromOpen : stored == 0u;
        if (stored != 0u && cameFromOpen) {
            ivec3 normal = ivec3(0);
            normal[axis] = -int(dirSign[axis]);
            VoxelFace face = unpackFace(voxelFaces.faces[faceIndex(cell, normal)]);
            vec3 hit = origin + dir * t;
            vec3 player = hit - toVoxel;
            float across = length(player.xz);
            if (face.tileSize.x > 0.0 && across < reach) {
                // Where on the face the ray lands, as Complementary lays a block's texture on its faces.
                vec3 local = fract(hit);
                vec3 n = abs(vec3(normal));
                vec2 onFace = 1.0 - local.zy * n.x - local.xz * n.y - local.xy * n.z;
                float travelled = length(viewPos) + t;
                float pixel = 2.0 * travelled / (viewHeight * gbufferProjection[1][1]);
                float lod = clamp(log2(pixel * 16.0 / max(abs(dot(vec3(normal), dir)), 0.2)), 0.0, 4.0);
                vec4 texel = textureLod(blockAtlas, face.tileOrigin + face.tileSize * onFace, lod);
                if (texel.a >= 0.1) {
                    int material = int(stored) - 1;
                    vec3 albedo = pow(texel.rgb * face.tint, vec3(2.2));
                    float emission = isLightId(material) ? 1.0 : isFaintLightId(material) ? 0.4 : 0.0;
                    vec3 hitView = (gbufferModelView * vec4(player, 1.0)).xyz;
                    vec3 normalView = mat3(gbufferModelView) * vec3(normal);
                    vec3 color = shade(albedo, hitView, normalView, lightLevels(face.light), material == MAT_LEAVES ? 0.5 : 0.0,
                        emission);
                    // A little darker in the corner of the open cell in front, beside the two nearest blocks there.
                    ivec3 front = cell + normal;
                    ivec3 sideA = ivec3(0);
                    ivec3 sideB = ivec3(0);
                    int a = axis == 0 ? 1 : 0;
                    int b = axis == 2 ? 1 : 2;
                    sideA[a] = local[a] < 0.5 ? -1 : 1;
                    sideB[b] = local[b] < 0.5 ? -1 : 1;
                    float open = (float(voxelEmpty(front + sideA)) + float(voxelEmpty(front + sideB))) * 0.5;
                    color *= 0.7 + 0.3 * open;
                    color = applyFog(color, hitView, lightLevels(face.light).y);
                    // Fade out toward the edge of the copy, across and up or down, so its end shows no line.
                    float shown = smoothstep(0.0, 16.0, reach - across)
                        * smoothstep(0.0, 8.0, float(VOXEL_SIZE.y / 2) - abs(player.y));
                    worldReflectionDistance = t;
                    return vec4(color, shown);
                }
                // The clear part of a leaf: the ray goes on, and the next face it meets was drawn.
                openHere = true;
            }
        }
        cameFromOpen = openHere;
        // On to the next cell along the ray.
        axis = tNext.x < tNext.y ? (tNext.x < tNext.z ? 0 : 2) : (tNext.y < tNext.z ? 1 : 2);
        t = tNext[axis];
        cell[axis] += int(dirSign[axis]);
        tNext[axis] += tDelta[axis];
        if (length((origin + dir * t - toVoxel).xz) > reach) {
            return vec4(0.0);
        }
    }
    return vec4(0.0);
}
#endif
#endif
