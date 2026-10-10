package dev.afterglow.core;

/**
 * What a pack's gbuffer program can read for one kind of draw: vanilla's vertex attributes and uniform
 * blocks, exposed under the names the rewriter maps legacy built-ins to.
 */
public record VertexLayout(DrawKind kind, String vertexPrelude, String fragmentPrelude, String atlasEpilogue,
                           String fragmentEpilogue) {
    /** True when atlas lookups must go through vanilla's nearest-texel function, as vanilla's own shader does. */
    public boolean atlasNearest() {
        return !atlasEpilogue.isEmpty();
    }

    /** Lightmap coordinates arrive as 0..240 integers; legacy packs expect this matrix to scale them to 0..1. */
    private static final String SHARED = """
        #define afterglow_Color Color
        #define afterglow_MultiTexCoord0 vec4(UV0, 0.0, 1.0)
        #define afterglow_MultiTexCoord1 vec4(vec2(UV2), 0.0, 1.0)
        #define afterglow_ModelView ModelViewMat
        #define afterglow_Projection ProjMat
        #define afterglow_MVP (ProjMat * ModelViewMat)
        #define afterglow_NormalMatrix mat3(ModelViewMat)
        #define afterglow_ftransform() (afterglow_MVP * afterglow_Vertex)
        const mat4 afterglow_TextureMatrix[2] = mat4[2](mat4(1.0),
            mat4(1.0 / 256.0, 0.0, 0.0, 0.0, 0.0, 1.0 / 256.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 1.0 / 32.0, 1.0 / 32.0, 0.0, 1.0));
        """;

    private static final String TERRAIN = """
        #include <minecraft:globals.glsl>
        #include <minecraft:projection.glsl>
        #include <minecraft:terrainglobals.glsl>
        #ifndef MULTIDRAW_TERRAIN
        #include <minecraft:chunksection.glsl>
        #endif
        layout(location = 0) in vec3 Position;
        layout(location = 1) in vec4 Color;
        layout(location = 2) in vec2 UV0;
        layout(location = 3) in ivec2 UV2;
        #ifdef MULTIDRAW_TERRAIN
        layout(location = 4) in ivec3 ChunkPosition;
        layout(location = 5) in float ChunkVisibility;
        #endif
        #define afterglow_Vertex vec4(Position + vec3(ChunkPosition - CameraBlockPos) + CameraOffset, 1.0)
        #define afterglow_Normal vec3(0.0, 1.0, 0.0)
        """ + SHARED;

    private static final String ENTITY = """
        #include <minecraft:dynamictransforms.glsl>
        #include <minecraft:projection.glsl>
        layout(location = 0) in vec3 Position;
        layout(location = 1) in vec4 Color;
        layout(location = 2) in vec2 UV0;
        layout(location = 3) in ivec2 UV1;
        layout(location = 4) in ivec2 UV2;
        layout(location = 5) in vec3 Normal;
        #define afterglow_Vertex vec4(Position, 1.0)
        #define afterglow_Normal Normal
        """ + SHARED;

    /** Declared before the pack's code, defined after it, where the pack's atlas sampler is in scope. */
    private static final String TERRAIN_FRAGMENT_PRELUDE = """
        #include <minecraft:terrainglobals.glsl>
        #include <minecraft:texture_sampling.glsl>
        vec4 afterglow_sampleAtlas(vec2 uv);
        vec4 afterglow_sampleAtlas(vec2 uv, float bias);
        """;

    private static final String TERRAIN_ATLAS_EPILOGUE = """

        vec4 afterglow_sampleAtlas(vec2 uv) { return sampleNearest(Sampler0, uv, 1.0 / vec2(TextureSize)); }
        vec4 afterglow_sampleAtlas(vec2 uv, float bias) { return afterglow_sampleAtlas(uv); }
        """;

    /** Runs the pack's main, then applies the alpha test vanilla does for cutout pipelines. */
    private static final String EPILOGUE = """

        void main() {
            afterglow_main();
        #ifdef ALPHA_CUTOUT
            if (afterglow_out0.a < ALPHA_CUTOUT) discard;
        #endif
        }
        """;

    public static VertexLayout of(DrawKind kind) {
        return kind == DrawKind.TERRAIN
            ? new VertexLayout(kind, TERRAIN, TERRAIN_FRAGMENT_PRELUDE, TERRAIN_ATLAS_EPILOGUE, EPILOGUE)
            : new VertexLayout(kind, ENTITY, "", "", EPILOGUE);
    }
}
