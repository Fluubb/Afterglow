#version 430 compatibility
// Keeps the eased world values (lib/eased.glsl) up to date, right after the shadow pass: each texel of the window
// works out what its column's values should be now and moves toward them at each channel's pace. Runs only where the
// pack's images can be bound; see shaders.properties.
#define EASED_WRITER
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/distort.glsl"
#include "/lib/eased.glsl"

layout (local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
// EASED_SIZE / 8 each way.
const ivec3 workGroups = ivec3(16, 16, 1);

#ifdef EASED_WORLD
uniform image2D eased_img;
uniform sampler2D shadowtex1;

// The floor under the water for the sunlight that comes in through a column at sea level: the first solid block the
// light meets on its way down, from the shadow map (water casts nothing into it), as a height less 64. False where
// the shadow map does not reach.
bool floorTarget(vec2 column, out float height) {
    vec3 toLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    vec3 entry = vec3(column.x + 0.5, 64.0, column.y + 0.5);
    vec4 clip = shadowProjection * (shadowModelView * vec4(entry - cameraPosition, 1.0));
    clip.xy = distortShadow(clip.xy);
    clip.z *= SHADOW_Z_SCALE;
    vec3 s = clip.xyz * 0.5 + 0.5;
    height = 0.0;
    if (s.x < 0.0 || s.x > 1.0 || s.y < 0.0 || s.y > 1.0) {
        return false;
    }
    float depth = textureLod(shadowtex1, s.xy, 0.0).r;
    // Nothing there: the shadow map is not drawn yet (the first frames), or the floor is out of its depth range. Not
    // known, rather than a floor far below that the column would then take a while to rise from.
    if (depth >= 0.9999) {
        return false;
    }
    // From shadow-map depth to blocks along the light: the projection is orthographic. Below 0 where something solid
    // stands above sea level there.
    float along = (depth - s.z) * 2.0 / SHADOW_Z_SCALE / abs(shadowProjection[2][2]);
    height = -along * max(toLight.y, 0.05);
    return true;
}

void main() {
    ivec2 texel = ivec2(gl_GlobalInvocationID.xy);
    vec2 column = easedColumn(vec2(texel));
    float stamp = easedStamp(column);
    vec4 old = imageLoad(eased_img, texel);
    bool held = old.a == stamp;
    float floorHeight;
    vec4 result;
    if (!floorTarget(column, floorHeight)) {
        // Out of the shadow map's reach: keep what the column had, if anything.
        result = held ? old : vec4(0.0);
    } else if (!held) {
        // A column new to this texel starts at its own value.
        result = vec4(floorHeight, 0.0, 0.0, stamp);
    } else {
        result = vec4(mix(old.r, floorHeight, easeStep(EASED_FLOOR_SECONDS)), old.g, old.b, stamp);
    }
    imageStore(eased_img, texel, result);
}
#else
void main() {}
#endif
