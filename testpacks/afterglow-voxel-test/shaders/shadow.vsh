#version 120
attribute vec4 mc_Entity;
attribute vec4 at_midBlock;
uniform mat4 shadowModelViewInverse;
uniform vec3 cameraPosition;
uniform int renderStage;
varying vec2 texcoord;
varying vec4 tint;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
writeonly uniform uimage3D voxel_img;
layout(std430, binding = 0) buffer counter {
    uint faces;
} faceCount;
#endif

void main() {
    gl_Position = ftransform();
    texcoord = gl_MultiTexCoord0.xy;
    tint = gl_Color;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    if (gl_VertexID % 4 == 0 && renderStage == MC_RENDER_STAGE_TERRAIN_SOLID) {
        // The block's centre, from the camera, then the voxel 32 blocks across and 16 high around the camera.
        vec3 model = gl_Vertex.xyz + at_midBlock.xyz / 64.0;
        vec3 scene = (shadowModelViewInverse * (gl_ModelViewMatrix * vec4(model, 1.0))).xyz;
        ivec3 voxel = ivec3(floor(scene + fract(cameraPosition))) + ivec3(32, 16, 32);
        if (all(greaterThanEqual(voxel, ivec3(0))) && all(lessThan(voxel, ivec3(64, 32, 64)))) {
            imageStore(voxel_img, voxel, uvec4(1u, 0u, 0u, 0u));
            atomicAdd(faceCount.faces, 1u);
        }
    }
#endif
}
