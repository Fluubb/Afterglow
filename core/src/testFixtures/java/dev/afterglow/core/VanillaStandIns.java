package dev.afterglow.core;

import java.util.Map;

/** Minimal copies of the vanilla include files gbuffer programs pull in, for compiling in tests. */
public final class VanillaStandIns {
    public static final Map<String, String> INCLUDES = Map.of(
        "texture_sampling.glsl", """
            vec4 sampleNearest(sampler2D source, vec2 uv, vec2 pixelSize) {
                return textureGrad(source, uv, dFdx(uv), dFdy(uv));
            }
            """,
        "globals.glsl", """
            layout(std140) uniform Globals {
                ivec3 CameraBlockPos;
                float GlintAlpha;
                vec3 CameraOffset;
                float GameTime;
                vec2 ScreenSize;
                int MenuBlurRadius;
                int UseRgss;
            };
            """,
        "projection.glsl", """
            layout(std140) uniform Projection {
                mat4 ProjMat;
            };
            """,
        "terrainglobals.glsl", """
            layout(std140) uniform TerrainUniform {
                mat4 ModelViewMat;
                ivec2 TextureSize;
            };
            """,
        "chunksection.glsl", """
            layout(std140) uniform ChunkSection {
                ivec3 ChunkPosition;
                float ChunkVisibility;
            };
            """,
        "dynamictransforms.glsl", """
            layout(std140) uniform DynamicTransforms {
                mat4 ModelViewMat;
                mat4 TextureMat;
                vec4 ColorModulator;
                vec3 ModelOffset;
            };
            """);

    private VanillaStandIns() {}
}
