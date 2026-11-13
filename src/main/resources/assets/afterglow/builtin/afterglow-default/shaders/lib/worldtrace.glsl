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
vec4 worldReflectionFrom(vec3 viewPos, vec3 worldRay, vec3 viewDir, float maxDistance) {
    worldReflectionDistance = 1e9;
    vec3 dir = mat3(gbufferModelViewInverse) * viewDir;
    vec3 toVoxel = cameraPositionFract + vec3(VOXEL_SIZE / 2);
    // In cell units: one unit a block, cell (0, 0, 0) the volume's corner.
    vec3 origin = worldRay + toVoxel + dir * 0.05;
    vec3 p0 = origin - toVoxel;
    float reach = worldReach();
    float a2d = dot(dir.xz, dir.xz);
    float c2d = dot(p0.xz, p0.xz) - reach * reach;
    if (c2d >= 0.0) {
        return vec4(0.0);
    }
    float tCircle = 1e9;
    if (a2d > 1e-8) {
        float halfB = dot(p0.xz, dir.xz);
        tCircle = (-halfB + sqrt(max(halfB * halfB - a2d * c2d, 0.0))) / a2d;
    }
    // Never 0: a ray along a plane of cells still steps one way, and never reaches that axis's next boundary.
    vec3 dirSign = vec3(greaterThanEqual(dir, vec3(0.0))) * 2.0 - 1.0;
    vec3 invDir = dirSign / max(abs(dir), vec3(1e-6));
    vec3 tDelta = abs(invDir);
    vec3 boxEnd = mix(vec3(0.0), vec3(VOXEL_SIZE), greaterThanEqual(dir, vec3(0.0)));
    vec3 tBoxAxis = (boxEnd - origin) * invDir;
    float tLimit = min(maxDistance, min(tCircle, min(tBoxAxis.x, min(tBoxAxis.y, tBoxAxis.z))));
    float t = 0.0;
    ivec3 cell = ivec3(floor(origin));
    if (!inVolume(cell) || tLimit <= 0.0) {
        return vec4(0.0);
    }
    vec3 tNext = ((vec3(cell) + max(dirSign, 0.0)) - origin) * invDir;
    int axis = -1;
    // Whether the ray reached this cell from an open one (or through the clear part of a leaf). A face between two
    // stored cells is never drawn, so its record is left over from another frame and another place: such faces are
    // passed by. The cell the ray starts in counts as where it came from.
    bool cameFromOpen = voxelEmpty(cell);
    bool hitFound = false;
    uint hitStored = 0u;
    ivec3 hitNormal = ivec3(0);
    int hitAxis = 0;
    vec2 hitLight = vec2(0.0);
    vec3 hitAlbedo = vec3(0.0);
    vec3 hitPos = vec3(0.0);
    ivec3 lodCell = ivec3(-1);
    bool lodEmpty = false;
    const int MAX_WORLD_STEPS = WORLD_REFLECTION_RANGE / 2;
    for (int i = 0; i < MAX_WORLD_STEPS; i++) {
        ivec3 nextLod = cell >> 2;
        if (nextLod != lodCell) {
            lodCell = nextLod;
            lodEmpty = texelFetch(voxel_lod_sampler, lodCell, 0).r == 0u;
        }
        if (lodEmpty) {
            // Nothing in this 4x4x4 block: go straight to where the ray leaves it.
            vec3 block = vec3(cell & ~3);
            vec3 tLeave = ((block + max(dirSign, 0.0) * 4.0) - origin) * invDir;
            float tOut = min(tLeave.x, min(tLeave.y, tLeave.z));
            if (tOut > tLimit) {
                break;
            }
            axis = tOut == tLeave.x ? 0 : tOut == tLeave.y ? 1 : 2;
            t = tOut;
            cell = ivec3(floor(origin + dir * (t + 1e-3)));
            if (!inVolume(cell)) {
                break;
            }
            tNext = ((vec3(cell) + max(dirSign, 0.0)) - origin) * invDir;
            cameFromOpen = true;
            continue;
        }
        uint stored = axis < 0 ? 0u : texelFetch(voxel_sampler, cell, 0).r;
        bool openHere = axis < 0 ? cameFromOpen : stored == 0u;
        if (stored != 0u && cameFromOpen) {
            ivec3 normal = ivec3(0);
            normal[axis] = -int(dirSign[axis]);
            VoxelFace face = unpackFace(voxelFaces.faces[faceIndex(cell, normal)]);
            vec3 hit = origin + dir * t;
            if (face.tileSize.x > 0.0) {
                // Where on the face the ray lands, as Complementary lays a block's texture on its faces.
                vec3 local = fract(hit);
                vec3 n = abs(vec3(normal));
                vec2 onFace = 1.0 - local.zy * n.x - local.xz * n.y - local.xy * n.z;
                float travelled = length(viewPos) + t;
                float pixel = 2.0 * travelled / (viewHeight * gbufferProjection[1][1]);
                float lod = clamp(log2(pixel * 16.0 / max(abs(dot(vec3(normal), dir)), 0.2)), 0.0, 4.0);
                vec4 texel = textureLod(blockAtlas, face.tileOrigin + face.tileSize * onFace, lod);
                if (texel.a >= 0.1) {
                    hitFound = true;
                    hitStored = stored;
                    hitNormal = normal;
                    hitAxis = axis;
                    hitLight = lightLevels(face.light);
                    hitAlbedo = pow(texel.rgb * face.tint, vec3(2.2));
                    hitPos = hit;
                    break;
                }
                // The clear part of a leaf: the ray goes on, and the next face it meets was drawn.
                openHere = true;
            }
        }
        cameFromOpen = openHere;
        // On to the next cell along the ray.
        axis = tNext.x < tNext.y ? (tNext.x < tNext.z ? 0 : 2) : (tNext.y < tNext.z ? 1 : 2);
        t = tNext[axis];
        if (t > tLimit) {
            break;
        }
        cell[axis] += int(dirSign[axis]);
        tNext[axis] += tDelta[axis];
    }
    if (!hitFound) {
        return vec4(0.0);
    }
    vec3 player = hitPos - toVoxel;
    float across = length(player.xz);
    int material = int(hitStored) - 1;
    float emission = isLightId(material) ? 1.0 : isFaintLightId(material) ? 0.4 : 0.0;
    vec3 hitView = (gbufferModelView * vec4(player, 1.0)).xyz;
    vec3 normalView = mat3(gbufferModelView) * vec3(hitNormal);
    vec3 color = shade(hitAlbedo, hitView, normalView, hitLight, material == MAT_LEAVES ? 0.5 : 0.0, emission);
    // A little darker in the corner of the open cell in front, beside the two nearest blocks there.
    vec3 local = fract(hitPos);
    ivec3 front = cell + hitNormal;
    ivec3 sideA = ivec3(0);
    ivec3 sideB = ivec3(0);
    int a = hitAxis == 0 ? 1 : 0;
    int b = hitAxis == 2 ? 1 : 2;
    sideA[a] = local[a] < 0.5 ? -1 : 1;
    sideB[b] = local[b] < 0.5 ? -1 : 1;
    float open = (float(voxelEmpty(front + sideA)) + float(voxelEmpty(front + sideB))) * 0.5;
    color *= 0.7 + 0.3 * open;
    color = applyFog(color, hitView, hitLight.y);
    // Fade out toward the edge of the copy, across and up or down, so its end shows no line.
    float shown = smoothstep(0.0, 16.0, reach - across)
        * smoothstep(0.0, 8.0, float(VOXEL_SIZE.y / 2) - abs(player.y));
    worldReflectionDistance = t;
    return vec4(color, shown);
}

vec4 worldReflection(vec3 viewPos, vec3 viewDir, float maxDistance) {
    return worldReflectionFrom(viewPos, (gbufferModelViewInverse * vec4(viewPos, 1.0)).xyz, viewDir, maxDistance);
}

vec4 worldReflection(vec3 viewPos, vec3 viewDir) {
    return worldReflection(viewPos, viewDir, 1e9);
}
#endif
#endif
