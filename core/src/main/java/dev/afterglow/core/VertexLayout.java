package dev.afterglow.core;

/**
 * What a pack's gbuffer program can read for one kind of draw: vanilla's vertex attributes and uniform
 * blocks, exposed under the names the rewriter maps legacy built-ins to. vertexEpilogue is GLSL that runs
 * after the pack's vertex main.
 */
public record VertexLayout(DrawKind kind, String vertexPrelude, String quadFetchPrelude, String fragmentPrelude,
                           String atlasEpilogue, String fragmentEpilogue, String vertexEpilogue) {
    /** The uniform name of the terrain vertex buffer bound as a texel buffer. */
    public static final String TEXEL_BUFFER = "AfterglowQuads";

    /** True for the terrain layout that computes the normal, tangent and mid-texture coordinate per quad. */
    public boolean quadFetch() {
        return !quadFetchPrelude.isEmpty();
    }

    /** True for the shadow layouts: that pass stores depth in the legacy convention, so gl_FragCoord.z needs no conversion. */
    public boolean ownDepth() {
        return !vertexEpilogue.isEmpty();
    }

    /** True when gl_ModelViewMatrix, gl_ProjectionMatrix and gl_NormalMatrix read the view bobbing from the uniform block. */
    public boolean viewBob() {
        return kind != DrawKind.HAND && !ownDepth();
    }

    /** True when atlas lookups must go through vanilla's nearest-texel function, as vanilla's own shader does. */
    public boolean atlasNearest() {
        return !atlasEpilogue.isEmpty();
    }

    private static final String ATTRIBUTES = """
        #define afterglow_Color Color
        #define afterglow_MultiTexCoord0 vec4(UV0, 0.0, 1.0)
        """;

    /** Lightmap coordinates arrive as 0..240 integers; legacy packs expect this matrix to scale them to 0..1. */
    private static final String TEXTURE_MATRIX = """
        #define afterglow_ftransform() (afterglow_MVP * afterglow_Vertex)
        const mat4 afterglow_TextureMatrix[2] = mat4[2](mat4(1.0),
            mat4(1.0 / 256.0, 0.0, 0.0, 0.0, 0.0, 1.0 / 256.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 1.0 / 32.0, 1.0 / 32.0, 0.0, 1.0));
        """;

    /**
     * The level is drawn with the view bobbing in the game's projection. Packs expect it in the view, where
     * gbufferModelView has it, so it is moved across: the product, and so the position on screen, is unchanged.
     */
    private static final String MATRICES = """
        #define afterglow_ModelView (%1$safterglowViewBob * ModelViewMat)
        #define afterglow_Projection (ProjMat * %1$safterglowViewBobInverse)
        #define afterglow_MVP (ProjMat * ModelViewMat)
        #define afterglow_NormalMatrix mat3(afterglow_ModelView)
        """.formatted(UniformLayout.MEMBER_PREFIX) + TEXTURE_MATRIX;

    /** The shadow pass and the hand are drawn with matrices of their own, which have no bobbing to move. */
    private static final String PASS_MATRICES = """
        #define afterglow_ModelView ModelViewMat
        #define afterglow_Projection ProjMat
        #define afterglow_MVP (ProjMat * ModelViewMat)
        #define afterglow_NormalMatrix mat3(ModelViewMat)
        """ + TEXTURE_MATRIX;

    private static final String TERRAIN_INPUTS = """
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
        #define afterglow_MultiTexCoord1 vec4(vec2(UV2 & 255), 0.0, 1.0)
        vec4 afterglow_entity() {
            int id = ((UV2.x >> 8) & 255) | (((UV2.y >> 8) & 255) << 8);
            return vec4(id == 0 ? -1.0 : float(id), 0.0, 0.0, 0.0);
        }
        """ + ATTRIBUTES;

    private static final String TERRAIN = TERRAIN_INPUTS + MATRICES;
    private static final String SHADOW_TERRAIN = TERRAIN_INPUTS + PASS_MATRICES;

    private static final String ENTITY_INPUTS = """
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
        #define afterglow_MultiTexCoord1 vec4(vec2(UV2 & 255), 0.0, 1.0)
        #define afterglow_MultiTexCoord2 vec4(vec2(UV1), 0.0, 1.0)
        int afterglow_code() {
            return ((UV2.x >> 8) & 255) | (((UV2.y >> 8) & 255) << 8);
        }
        """ + ATTRIBUTES;

    private static final String ENTITY = ENTITY_INPUTS + MATRICES;
    private static final String HAND = ENTITY_INPUTS + PASS_MATRICES;

    /**
     * The sky is drawn with position-only vertices: its colour (the sky colour, the brightness of the stars, the
     * tint of the sun) is the game's colour modulator, and it is fully sky-lit.
     */
    private static final String SKY = """
        #include <minecraft:dynamictransforms.glsl>
        #include <minecraft:projection.glsl>
        layout(location = 0) in vec3 Position;
        #define afterglow_Vertex vec4(Position, 1.0)
        #define afterglow_Normal vec3(0.0, 1.0, 0.0)
        #define afterglow_MultiTexCoord1 vec4(240.0, 240.0, 0.0, 1.0)
        """;

    private static final String SKY_BASIC = SKY + """
        #define afterglow_Color ColorModulator
        #define afterglow_MultiTexCoord0 vec4(0.0, 0.0, 0.0, 1.0)
        """ + MATRICES;

    private static final String SKY_SUNRISE = SKY + """
        layout(location = 1) in vec4 Color;
        #define afterglow_Color (Color * ColorModulator)
        #define afterglow_MultiTexCoord0 vec4(0.0, 0.0, 0.0, 1.0)
        """ + MATRICES;

    private static final String SKY_TEXTURED = SKY + """
        layout(location = 1) in vec2 UV0;
        #define afterglow_Color ColorModulator
        #define afterglow_MultiTexCoord0 vec4(UV0, 0.0, 1.0)
        """ + MATRICES;

    /**
     * Particles, rain and snow: position, texture coordinate, colour and lightmap coordinate, and no normal. The
     * game's particle shader multiplies by the colour modulator; so does gl_Color here.
     */
    private static final String PARTICLE = """
        #include <minecraft:dynamictransforms.glsl>
        #include <minecraft:projection.glsl>
        layout(location = 0) in vec3 Position;
        layout(location = 1) in vec2 UV0;
        layout(location = 2) in vec4 Color;
        layout(location = 3) in ivec2 UV2;
        #define afterglow_Vertex vec4(Position, 1.0)
        #define afterglow_Normal vec3(0.0, 1.0, 0.0)
        #define afterglow_MultiTexCoord1 vec4(vec2(UV2), 0.0, 1.0)
        #define afterglow_Color (Color * ColorModulator)
        #define afterglow_MultiTexCoord0 vec4(UV0, 0.0, 1.0)
        """ + MATRICES;

    /** Terrain without the quad fetch: what slice 2 provided. */
    private static final String TERRAIN_CONSTANTS = """
        #define afterglow_Normal vec3(0.0, 1.0, 0.0)
        """;

    /** Terrain with the quad fetch: the values are assigned in the generated main before the pack's code runs. */
    private static final String TERRAIN_COMPUTED = """
        vec3 afterglow_NormalValue = vec3(0.0, 1.0, 0.0);
        #define afterglow_Normal afterglow_NormalValue
        """;

    /**
     * Reads the quad's corners from the terrain vertex buffer bound as R32 float texels: 7 texels per vertex,
     * position in 0..2, UV0 in 4..5. Sections are aligned to four vertices and terrain is quads only, so the
     * quad's first vertex is the index rounded down to a multiple of four.
     */
    private static final String QUAD_FETCH = """
        uniform samplerBuffer AfterglowQuads;
        vec3 afterglow_cornerPos(int v) {
            int t = v * 7;
            return vec3(texelFetch(AfterglowQuads, t).r, texelFetch(AfterglowQuads, t + 1).r, texelFetch(AfterglowQuads, t + 2).r);
        }
        vec2 afterglow_cornerUv(int v) {
            int t = v * 7 + 4;
            return vec2(texelFetch(AfterglowQuads, t).r, texelFetch(AfterglowQuads, t + 1).r);
        }
        int afterglow_firstCorner() {
            return gl_VertexIndex - (gl_VertexIndex & 3);
        }
        vec3 afterglow_quadNormal() {
            int f = afterglow_firstCorner();
            vec3 p0 = afterglow_cornerPos(f);
            vec3 n = cross(afterglow_cornerPos(f + 1) - p0, afterglow_cornerPos(f + 2) - p0);
            float len = length(n);
            return len > 0.0 ? n / len : vec3(0.0, 1.0, 0.0);
        }
        vec4 afterglow_quadTangent() {
            int f = afterglow_firstCorner();
            vec3 p0 = afterglow_cornerPos(f);
            vec3 e1 = afterglow_cornerPos(f + 1) - p0;
            vec3 e2 = afterglow_cornerPos(f + 2) - p0;
            vec2 uv0 = afterglow_cornerUv(f);
            vec2 d1 = afterglow_cornerUv(f + 1) - uv0;
            vec2 d2 = afterglow_cornerUv(f + 2) - uv0;
            float det = d1.x * d2.y - d2.x * d1.y;
            vec3 n = cross(e1, e2);
            float len = length(n);
            if (det == 0.0 || len == 0.0) {
                return vec4(1.0, 0.0, 0.0, 1.0);
            }
            n /= len;
            vec3 t = (e1 * d2.y - e2 * d1.y) / det;
            vec3 b = (e2 * d1.x - e1 * d2.x) / det;
            t = t - n * dot(n, t);
            float tl = length(t);
            if (tl == 0.0) {
                return vec4(1.0, 0.0, 0.0, 1.0);
            }
            t /= tl;
            // Handedness as OptiFine and Iris define it: the sign of dot(bitangent, cross(tangent, normal)).
            return vec4(t, dot(cross(t, n), b) < 0.0 ? -1.0 : 1.0);
        }
        vec4 afterglow_quadMidUv() {
            int f = afterglow_firstCorner();
            vec2 mid = (afterglow_cornerUv(f) + afterglow_cornerUv(f + 1) + afterglow_cornerUv(f + 2) + afterglow_cornerUv(f + 3)) * 0.25;
            return vec4(mid, 0.0, 1.0);
        }
        vec4 afterglow_quadMidBlock() {
            int f = afterglow_firstCorner();
            vec3 p0 = afterglow_cornerPos(f);
            vec3 p1 = afterglow_cornerPos(f + 1);
            vec3 p2 = afterglow_cornerPos(f + 2);
            vec3 p3 = afterglow_cornerPos(f + 3);
            vec3 n = cross(p2 - p0, p3 - p1);
            float len = length(n);
            n = len > 0.0 ? n / len : vec3(0.0, 1.0, 0.0);
            vec3 block = floor((p0 + p1 + p2 + p3) * 0.25 - n * (1.0 / 64.0)) + 0.5;
            return vec4((block - afterglow_cornerPos(gl_VertexIndex)) * 64.0, 0.0);
        }
        """;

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
        #ifndef AFTERGLOW_NO_ALPHA_TEST
        #ifdef AFTERGLOW_ALPHA_TEST
            if (!(afterglow_out0.a > AFTERGLOW_ALPHA_TEST)) discard;
        #elif defined(ALPHA_CUTOUT)
            if (afterglow_out0.a < ALPHA_CUTOUT) discard;
        #endif
        #endif
        }
        """;

    /** The varying that carries an entity-format vertex's code to the fragment stage. */
    public static final String CODE_VARYING = "afterglow_vCode";

    /**
     * Turns a vertex's code into the pack's entityId or blockEntityId (see EntityIds). The table is a define the
     * compiler adds for a pack that lists entities.
     */
    public static final String ID_DECODE = """
        #ifdef AFTERGLOW_ENTITY_COUNT
        const int afterglow_entityTable[AFTERGLOW_ENTITY_COUNT] = int[AFTERGLOW_ENTITY_COUNT](AFTERGLOW_ENTITY_IDS);
        #endif
        int afterglow_entityIdOf(int code) {
        #ifdef AFTERGLOW_ENTITY_COUNT
            int place = code & 32767;
            if ((code & 32768) == 0 && place >= 1 && place <= AFTERGLOW_ENTITY_COUNT) {
                return afterglow_entityTable[place - 1];
            }
        #endif
            return 0;
        }
        int afterglow_blockEntityIdOf(int code) {
            return (code & 32768) != 0 ? code & 32767 : 0;
        }
        """;

    public static VertexLayout of(DrawKind kind) {
        if (kind.isTerrain()) {
            return new VertexLayout(kind, TERRAIN + TERRAIN_CONSTANTS, "", TERRAIN_FRAGMENT_PRELUDE, TERRAIN_ATLAS_EPILOGUE, EPILOGUE, "");
        }
        String prelude = switch (kind) {
            case SKY_BASIC -> SKY_BASIC;
            case SKY_SUNRISE -> SKY_SUNRISE;
            case SKY_TEXTURED -> SKY_TEXTURED;
            case PARTICLE, TRANSLUCENT_PARTICLE, WEATHER -> PARTICLE;
            case HAND -> HAND;
            default -> ENTITY;
        };
        return new VertexLayout(kind, prelude, "", "", "", EPILOGUE, "");
    }

    /** Terrain with per-quad normal, tangent and mid-texture coordinate. Needs the texel buffer bound. */
    public static VertexLayout terrainQuadFetch() {
        return terrainQuadFetch(DrawKind.TERRAIN);
    }

    /** The same for either terrain kind. */
    public static VertexLayout terrainQuadFetch(DrawKind kind) {
        return new VertexLayout(kind, TERRAIN + TERRAIN_COMPUTED, QUAD_FETCH, TERRAIN_FRAGMENT_PRELUDE,
            TERRAIN_ATLAS_EPILOGUE, EPILOGUE, "");
    }

    /**
     * A shadow program writes its own clip position with the shadow matrices, which are in the legacy
     * convention (z from -w to w). A backend whose depth range is 0..1 needs it mapped after the pack's main.
     */
    private static final String SHADOW_CLIP = """
        #ifdef AFTERGLOW_Z_ZERO_TO_ONE
            gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;
        #endif
        """;

    /** Sodium's uniform block for terrain, as its own shaders declare it. */
    private static final String SODIUM_GLOBALS = """
        layout(std140) uniform u_Globals {
            mat4 u_ProjectionMatrix;
            mat4 u_ModelViewMatrix;
            vec4 u_FogColor;
            vec2 u_EnvironmentFog;
            vec2 u_RenderFog;
            vec2 u_TexelSize;
            vec2 u_TexCoordShrink;
            float u_FadePeriodInv;
            bool u_UseRGSS;
        };
        """;

    /**
     * Sodium's terrain vertex: a position packed into two words (twenty bits a coordinate, in a section drawn
     * from -8 to 24), a texture coordinate of fifteen bits and a bias bit, the light as two bytes that already
     * hold the half-texel offset, and the section's place in its region. The four attributes after those are
     * Afterglow's, written by the vertex type the mod gives Sodium.
     */
    private static final String SODIUM_INPUTS = SODIUM_GLOBALS + """
        #ifdef VULKAN
        layout(push_constant) uniform afterglow_SodiumRegion {
            vec3 u_RegionOffset;
            int u_CurrentTime;
            uint u_RegionID;
        };
        #else
        uniform vec3 u_RegionOffset;
        #endif
        layout(location = 0) in uvec2 a_Position;
        layout(location = 1) in vec4 a_Color;
        layout(location = 2) in uvec2 a_TexCoord;
        layout(location = 3) in uvec4 a_LightAndData;
        layout(location = 4) in vec4 a_AfterglowNormal;
        layout(location = 5) in vec4 a_AfterglowTangent;
        layout(location = 6) in vec2 a_AfterglowMidTex;
        layout(location = 7) in uvec2 a_AfterglowBlock;
        #define ModelViewMat u_ModelViewMatrix
        #define ProjMat u_ProjectionMatrix
        vec3 afterglow_sodiumLocal() {
            uvec3 hi = (uvec3(a_Position.x) >> uvec3(0u, 10u, 20u)) & 0x3FFu;
            uvec3 lo = (uvec3(a_Position.y) >> uvec3(0u, 10u, 20u)) & 0x3FFu;
            return vec3((hi << 10u) | lo) * (32.0 / 1048576.0) - 8.0;
        }
        vec3 afterglow_sodiumPosition() {
            vec3 section = vec3((uvec3(a_LightAndData.w) >> uvec3(5u, 0u, 2u)) & uvec3(7u, 3u, 7u)) * 16.0;
            return afterglow_sodiumLocal() + section + u_RegionOffset;
        }
        vec2 afterglow_sodiumUv() {
            vec2 bias = mix(vec2(-1.0), vec2(1.0), bvec2(a_TexCoord >> 15u));
            return bias * u_TexCoordShrink + vec2(a_TexCoord & 32767u) / 32768.0;
        }
        #define afterglow_Vertex vec4(afterglow_sodiumPosition(), 1.0)
        #define afterglow_MultiTexCoord1 vec4(vec2(a_LightAndData.xy) - 8.0, 0.0, 1.0)
        vec4 afterglow_entity() {
            int id = int(a_AfterglowBlock.x);
            return vec4(id == 0 ? -1.0 : float(id), 0.0, 0.0, 0.0);
        }
        #define afterglow_Color a_Color
        #define afterglow_MultiTexCoord0 vec4(afterglow_sodiumUv(), 0.0, 1.0)
        """;

    /** The per-quad values, which a Sodium vertex carries itself: nothing is read from the vertex buffer. */
    private static final String SODIUM_QUADS = """
        vec3 afterglow_quadNormal() {
            float len = length(a_AfterglowNormal.xyz);
            return len > 0.0 ? a_AfterglowNormal.xyz / len : vec3(0.0, 1.0, 0.0);
        }
        vec4 afterglow_quadTangent() {
            float len = length(a_AfterglowTangent.xyz);
            return len > 0.0 ? vec4(a_AfterglowTangent.xyz / len, a_AfterglowTangent.w < 0.0 ? -1.0 : 1.0) : vec4(1.0, 0.0, 0.0, 1.0);
        }
        vec4 afterglow_quadMidUv() {
            return vec4(a_AfterglowMidTex, 0.0, 1.0);
        }
        vec4 afterglow_quadMidBlock() {
            vec3 block = vec3((uvec3(a_AfterglowBlock.y) >> uvec3(0u, 5u, 10u)) & 31u) - 8.0 + 0.5;
            return vec4((block - afterglow_sodiumLocal()) * 64.0, 0.0);
        }
        """;

    private static final String SODIUM_FRAGMENT_PRELUDE = SODIUM_GLOBALS + """
        #include <minecraft:texture_sampling.glsl>
        vec4 afterglow_sampleAtlas(vec2 uv);
        vec4 afterglow_sampleAtlas(vec2 uv, float bias);
        """;

    private static final String SODIUM_ATLAS_EPILOGUE = """

        vec4 afterglow_sampleAtlas(vec2 uv) { return sampleNearest(Sampler0, uv, u_TexelSize); }
        vec4 afterglow_sampleAtlas(vec2 uv, float bias) { return afterglow_sampleAtlas(uv); }
        """;

    /** Sodium binds the block atlas and the lightmap under its own names. */
    private static final String SODIUM_SAMPLERS = "#define Sampler0 u_BlockTex\n#define Sampler2 u_LightTex\n";

    /**
     * A terrain program's vertex or fragment source, as built for the game's own terrain, turned into the one
     * that draws Sodium's: the same pack code over Sodium's vertex data and uniforms.
     */
    public static String forSodium(String terrainSource) {
        boolean vertex = terrainSource.contains(TERRAIN_INPUTS);
        if (!vertex && !terrainSource.contains(TERRAIN_FRAGMENT_PRELUDE)) {
            throw new IllegalArgumentException("not a terrain program's source");
        }
        String source = terrainSource.replace(TERRAIN_INPUTS, SODIUM_INPUTS).replace(QUAD_FETCH, SODIUM_QUADS)
            .replace(TERRAIN_FRAGMENT_PRELUDE, SODIUM_FRAGMENT_PRELUDE).replace(TERRAIN_ATLAS_EPILOGUE, SODIUM_ATLAS_EPILOGUE);
        int firstLineEnd = source.indexOf('\n') + 1;
        return source.substring(0, firstLineEnd) + SODIUM_SAMPLERS + source.substring(firstLineEnd);
    }

    /**
     * The game's entity vertex, for the shadow program drawing entities: they have their own normal, and are not
     * blocks, so mc_Entity reads -1 as it does for anything that is not a block.
     */
    private static final String SHADOW_ENTITY_INPUTS = ENTITY_INPUTS + """
        vec4 afterglow_entity() {
            return vec4(-1.0, 0.0, 0.0, 0.0);
        }
        """;

    /** Entity textures are not the block atlas: they are sampled as the game's entity shaders sample them. */
    private static final String ENTITY_FRAGMENT_PRELUDE = """
        vec4 afterglow_sampleAtlas(vec2 uv);
        vec4 afterglow_sampleAtlas(vec2 uv, float bias);
        """;

    private static final String ENTITY_ATLAS_EPILOGUE = """

        vec4 afterglow_sampleAtlas(vec2 uv) { return texture(Sampler0, uv); }
        vec4 afterglow_sampleAtlas(vec2 uv, float bias) { return texture(Sampler0, uv, bias); }
        """;

    /**
     * The shadow program's vertex or fragment source, as built for terrain (without the quad fetch), turned into
     * the one that draws entities into the shadow map: the same pack code over the game's entity vertex.
     */
    public static String forEntityShadow(String shadowSource) {
        String terrainVertex = SHADOW_TERRAIN + TERRAIN_CONSTANTS;
        if (shadowSource.contains(terrainVertex)) {
            return shadowSource.replace(terrainVertex, SHADOW_ENTITY_INPUTS + PASS_MATRICES);
        }
        if (shadowSource.contains(TERRAIN_FRAGMENT_PRELUDE)) {
            return shadowSource.replace(TERRAIN_FRAGMENT_PRELUDE, ENTITY_FRAGMENT_PRELUDE)
                .replace(TERRAIN_ATLAS_EPILOGUE, ENTITY_ATLAS_EPILOGUE);
        }
        throw new IllegalArgumentException("not a shadow program's source");
    }

    /** Terrain drawn into the shadow map. */
    public static VertexLayout shadow() {
        return new VertexLayout(DrawKind.TERRAIN, SHADOW_TERRAIN + TERRAIN_CONSTANTS, "", TERRAIN_FRAGMENT_PRELUDE,
            TERRAIN_ATLAS_EPILOGUE, EPILOGUE, SHADOW_CLIP);
    }

    public static VertexLayout shadowQuadFetch() {
        return new VertexLayout(DrawKind.TERRAIN, SHADOW_TERRAIN + TERRAIN_COMPUTED, QUAD_FETCH, TERRAIN_FRAGMENT_PRELUDE,
            TERRAIN_ATLAS_EPILOGUE, EPILOGUE, SHADOW_CLIP);
    }
}
