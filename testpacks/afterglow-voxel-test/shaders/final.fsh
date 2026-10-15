#version 120
// The frame. In the bottom-left corner, the layer of voxels at the player's feet seen from above: white where the
// shadow program stored a block (left square) and cyan where shadowcomp copied one (right square).
uniform sampler2D colortex0;
uniform vec3 cameraPosition;
uniform float viewWidth;
uniform float viewHeight;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D voxel_sampler;
uniform usampler3D copy_sampler;
#endif
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    float side = 0.3 * viewHeight;
    vec2 pixel = gl_FragCoord.xy;
    int layer = 16 + int(floor(fract(cameraPosition.y) - 1.62)) - 1;
    if (pixel.y < side && pixel.x < 2.0 * side) {
        bool copy = pixel.x >= side;
        vec2 inSquare = vec2(pixel.x - (copy ? side : 0.0), pixel.y) / side;
        ivec3 voxel = ivec3(int(inSquare.x * 64.0), layer, int((1.0 - inSquare.y) * 64.0));
        uint v = copy ? texelFetch(copy_sampler, voxel, 0).r : texelFetch(voxel_sampler, voxel, 0).r;
        color = v == 0u ? vec3(0.1) : (copy ? vec3(0.0, 1.0, 1.0) : vec3(1.0));
    }
#endif
    gl_FragColor = vec4(color, 1.0);
}
