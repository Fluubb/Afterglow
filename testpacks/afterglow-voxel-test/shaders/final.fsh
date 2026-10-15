#version 120
// The frame. Along the bottom-left: the layer of voxels at the player's feet seen from above, white where the
// shadow program stored a block (first square) and cyan where shadowcomp copied one (second); a square that is
// green once the shadow program has counted terrain faces in a storage buffer, red before (third); and a corner of
// the block atlas, read through a custom texture (fourth, on OpenGL too), with its bottom quarter read through a
// custom texture naming a texture the game does not have; and two squares that are green once the shadow program
// (fifth) and shadowcomp (sixth) have read the block atlas through the same custom texture, red before.
uniform sampler2D colortex0;
uniform sampler2D textureAtlas;
uniform sampler2D missing;
uniform vec3 cameraPosition;
uniform float viewWidth;
uniform float viewHeight;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D voxel_sampler;
uniform usampler3D copy_sampler;
layout(std430, binding = 0) readonly buffer counter {
    uint faces;
    uint atlasInShadow;
    uint atlasInCompute;
} faceCount;
#endif
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    float side = 0.3 * viewHeight;
    vec2 pixel = gl_FragCoord.xy;
    int square = int(floor(pixel.x / side));
    vec2 inSquare = vec2(pixel.x - float(square) * side, pixel.y) / side;
    if (pixel.y < side && square == 3) {
        color = inSquare.y < 0.25 ? texture2D(missing, inSquare).rgb : texture2D(textureAtlas, inSquare * 0.25).rgb;
    }
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    int layer = 16 + int(floor(fract(cameraPosition.y) - 1.62)) - 1;
    if (pixel.y < side && square < 2) {
        bool copy = square == 1;
        ivec3 voxel = ivec3(int(inSquare.x * 64.0), layer, int((1.0 - inSquare.y) * 64.0));
        uint v = copy ? texelFetch(copy_sampler, voxel, 0).r : texelFetch(voxel_sampler, voxel, 0).r;
        color = v == 0u ? vec3(0.1) : (copy ? vec3(0.0, 1.0, 1.0) : vec3(1.0));
    }
    if (pixel.y < side && square == 2) {
        color = faceCount.faces > 0u ? vec3(0.1, 0.9, 0.2) : vec3(0.9, 0.1, 0.1);
    }
    if (pixel.y < side && (square == 4 || square == 5)) {
        uint seen = square == 4 ? faceCount.atlasInShadow : faceCount.atlasInCompute;
        color = seen > 0u ? vec3(0.1, 0.9, 0.2) : vec3(0.9, 0.1, 0.1);
    }
#endif
    gl_FragColor = vec4(color, 1.0);
}
