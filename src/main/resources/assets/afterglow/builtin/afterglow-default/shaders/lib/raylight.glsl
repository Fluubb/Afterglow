#ifndef RAYLIGHT_GLSL
#define RAYLIGHT_GLSL
#if defined SHADOWS && VOLUMETRIC_LIGHT > 0
// The sunlight deferred found along the view ray, its 4x4 pattern averaged out: four filtered reads, each halfway
// between four texels and so their mean, together covering the 4x4 block from two texels left and below.
float rayLight() {
    vec2 px = 1.0 / vec2(viewWidth, viewHeight);
    return 0.25 * (texture2D(colortex6, texcoord + vec2(-1.5, -1.5) * px).g
        + texture2D(colortex6, texcoord + vec2(0.5, -1.5) * px).g
        + texture2D(colortex6, texcoord + vec2(-1.5, 0.5) * px).g
        + texture2D(colortex6, texcoord + vec2(0.5, 0.5) * px).g);
}
#endif
#endif
