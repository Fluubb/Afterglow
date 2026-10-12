package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BlockEntityStageTest {
    static final String FINAL =
        "uniform sampler2D colortex0;\nvarying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord); }\n";
    /** Reads both IDs in both stages, as packs do, and has a varying of its own. */
    static final String VERTEX = """
        #version 120
        uniform int entityId;
        uniform int blockEntityId;
        varying vec2 uv;
        varying vec2 lm;
        void main() {
            uv = gl_MultiTexCoord0.xy;
            lm = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
            gl_Position = ftransform();
            if (entityId == 10101 || blockEntityId == 252) gl_Position.xy *= 1.0;
        }
        """;
    static final String FRAGMENT = """
        #version 120
        uniform int entityId;
        uniform int blockEntityId;
        uniform sampler2D texture;
        varying vec2 uv;
        varying vec2 lm;
        void main() {
            vec4 c = texture2D(texture, uv);
            if (entityId == 10101) c.rgb = vec3(1.0);
            if (blockEntityId == 252) c.rgb = vec3(0.0);
            gl_FragData[0] = c * lm.y;
        }
        """;

    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static void write(Path root, String path, String text) throws Exception {
        Files.createDirectories(root.resolve(path).getParent());
        Files.writeString(root.resolve(path), text);
    }

    static CompiledPack compile(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    static Optional<GbufferProgram> of(CompiledPack pack, DrawKind kind) {
        return pack.gbufferPrograms().stream().filter(p -> p.kind() == kind).findFirst();
    }

    @Test
    void blockEntitiesHaveAProgramOnlyWhenThePackHasOneForThem() {
        assertEquals(Optional.of("gbuffers_block"), ProgramSelector.select(DrawKind.BLOCK_ENTITY, Set.copyOf(ProgramSelector.GBUFFER_NAMES)));
        assertEquals(Optional.empty(),
            ProgramSelector.select(DrawKind.BLOCK_ENTITY, Set.of("gbuffers_entities", "gbuffers_terrain", "gbuffers_textured")));
        assertSame(PassStage.OPAQUE, DrawKind.BLOCK_ENTITY.stage());
        assertTrue(DrawKind.BLOCK_ENTITY.entityFormat() && DrawKind.HAND.entityFormat() && !DrawKind.TERRAIN.entityFormat());
    }

    @Test
    void entityIdsAreTurnedIntoPlacesAndBack() {
        EntityIds ids = EntityIds.parse("""
            # comment
            entity.50004=lightning_bolt
            entity.10100=minecraft:item_frame minecraft:painting modded:thing
            entity.50000=end_crystal
            block.7=minecraft:stone
            """);
        assertTrue(ids.warnings().isEmpty(), ids.warnings().toString());
        assertEquals(1, ids.codeFor("minecraft", "painting"));
        assertEquals(1, ids.codeFor("modded", "thing"));
        assertEquals(2, ids.codeFor("minecraft", "end_crystal"));
        assertEquals(3, ids.codeFor("minecraft", "lightning_bolt"));
        assertEquals(0, ids.codeFor("minecraft", "cow"));
        assertEquals(0, ids.codeFor("minecraft", "stone"), "a block line is not an entity");
        assertEquals(50004, ids.idOf(3));
        assertEquals(0, ids.idOf(0));
        assertEquals(0, ids.idOf(4));
        assertEquals(0, ids.idOf(EntityIds.BLOCK_ENTITY | 3), "a block entity has no entity ID");
        assertEquals("#define AFTERGLOW_ENTITY_COUNT 3\n#define AFTERGLOW_ENTITY_IDS 10100, 50000, 50004\n", ids.defines());
        assertEquals("", EntityIds.NONE.defines());
        assertTrue(EntityIds.NONE.isEmpty());
    }

    @Test
    void theIdsAreReadFromTheVertexAndHandedToTheFragmentStage() throws Exception {
        VertexLayout layout = VertexLayout.of(DrawKind.ENTITY);
        GlslRewriter.Result vertex = GlslRewriter.rewriteGbuffer(VERTEX, GlslRewriter.Stage.VERTEX, layout, new int[0],
            GlslRewriter.Varyings.NONE);
        assertEquals(java.util.List.of(), vertex.unknownUniforms());
        assertTrue(vertex.source().contains("int entityId = afterglow_entityIdOf(afterglow_code());"), vertex.source());
        assertTrue(vertex.source().contains("int blockEntityId = afterglow_blockEntityIdOf(afterglow_code());"), vertex.source());
        // After the pack's two varyings.
        assertEquals(2, vertex.varyings().locations().get(VertexLayout.CODE_VARYING));
        assertTrue(vertex.source().contains("layout(location = 2) flat out int afterglow_vCode;"), vertex.source());
        assertTrue(vertex.source().contains("afterglow_vCode = afterglow_code();"), vertex.source());
        // The lightmap coordinate no longer includes the code.
        assertTrue(vertex.source().contains("vec2(UV2 & 255)"), vertex.source());

        GlslRewriter.Result fragment = GlslRewriter.rewriteGbuffer(FRAGMENT, GlslRewriter.Stage.FRAGMENT, layout, new int[] {0},
            vertex.varyings());
        assertEquals(java.util.List.of(), fragment.unknownUniforms());
        assertTrue(fragment.source().contains("layout(location = 2) flat in int afterglow_vCode;"), fragment.source());
        assertTrue(fragment.source().contains("int entityId = afterglow_entityIdOf(afterglow_vCode);"), fragment.source());
        assertFalse(fragment.usesUniformBlock());
    }

    @Test
    void aProgramThatReadsNeitherStillHandsTheCodeOnButDeclaresNothingInTheFragmentStage() throws Exception {
        VertexLayout layout = VertexLayout.of(DrawKind.HAND);
        GlslRewriter.Result vertex = GlslRewriter.rewriteGbuffer("void main() { gl_Position = ftransform(); }\n",
            GlslRewriter.Stage.VERTEX, layout, new int[0], GlslRewriter.Varyings.NONE);
        assertTrue(vertex.source().contains("flat out int afterglow_vCode;"), vertex.source());
        assertFalse(vertex.source().contains("afterglow_entityTable"), vertex.source());
        GlslRewriter.Result fragment = GlslRewriter.rewriteGbuffer("void main() { gl_FragData[0] = vec4(1.0); }\n",
            GlslRewriter.Stage.FRAGMENT, layout, new int[] {0}, vertex.varyings());
        assertFalse(fragment.source().contains("afterglow_vCode"), fragment.source());
    }

    @Test
    void otherKindsLeaveTheUniformsAlone() throws Exception {
        GlslRewriter.Result terrain = GlslRewriter.rewriteGbuffer(VERTEX, GlslRewriter.Stage.VERTEX, VertexLayout.of(DrawKind.TERRAIN),
            new int[0], GlslRewriter.Varyings.NONE);
        assertEquals(java.util.List.of("entityId", "blockEntityId"), terrain.unknownUniforms());
        assertFalse(terrain.source().contains("afterglow_vCode"));
        GlslRewriter.Result post = GlslRewriter.rewrite(FRAGMENT, GlslRewriter.Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS);
        assertEquals(java.util.List.of("entityId", "blockEntityId"), post.unknownUniforms());
    }

    @Test
    void aPackWithABlockProgramAndEntityIdsCompiles(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", FINAL);
        for (String name : new String[] {"gbuffers_entities", "gbuffers_block", "gbuffers_hand"}) {
            write(tmp, "shaders/" + name + ".vsh", VERTEX);
            write(tmp, "shaders/" + name + ".fsh", FRAGMENT);
        }
        write(tmp, "shaders/entity.properties", "#if MC_VERSION >= 11300\nentity.50004=lightning_bolt\n#else\nentity.9=old\n#endif\nentity.10101=end_crystal\n");
        write(tmp, "shaders/block.properties", "block.252=minecraft:end_portal\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", java.util.Map.of(), java.util.Map.of("MC_VERSION", "260300")));
            CompiledPack compiled = PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES);
            assertNull(compiled.gbufferError(), compiled.gbufferError());
            assertEquals("gbuffers_block", of(compiled, DrawKind.BLOCK_ENTITY).orElseThrow().programName());
            assertEquals("gbuffers_entities", of(compiled, DrawKind.ENTITY).orElseThrow().programName());
            assertEquals(2, compiled.entityIds().codeFor("minecraft", "lightning_bolt"));
            assertEquals(0, compiled.entityIds().codeFor("minecraft", "old"));
            GbufferProgram block = of(compiled, DrawKind.BLOCK_ENTITY).orElseThrow();
            assertTrue(block.fragmentSource().contains("#define AFTERGLOW_ENTITY_IDS 10101, 50004"), block.fragmentSource());
            // The block entity's ID is its block's: the table must be there for the mod to put it on the vertices.
            assertTrue(block.readsBlockId());
            assertEquals(252, compiled.blockProperties().idFor("minecraft", "end_portal", java.util.Map.of()));
            assertFalse(compiled.unknownUniforms().contains("entityId") || compiled.unknownUniforms().contains("blockEntityId"),
                compiled.unknownUniforms().toString());
        }
    }

    @Test
    void aPackWithoutABlockProgramHasNoBlockEntityKind(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", FINAL);
        write(tmp, "shaders/gbuffers_entities.vsh", VERTEX);
        write(tmp, "shaders/gbuffers_entities.fsh", FRAGMENT);
        write(tmp, "shaders/gbuffers_terrain.vsh", "void main() { gl_Position = ftransform(); }\n");
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        CompiledPack compiled = compile(tmp);
        assertNull(compiled.gbufferError(), compiled.gbufferError());
        assertTrue(of(compiled, DrawKind.BLOCK_ENTITY).isEmpty());
        assertTrue(of(compiled, DrawKind.ENTITY).isPresent());
    }
}
