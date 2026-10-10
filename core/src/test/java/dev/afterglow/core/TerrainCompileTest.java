package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TerrainCompileTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static CompiledPack compile(Path root, String name) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load(name, files), validator, VanillaStandIns.INCLUDES);
        }
    }

    static CompiledPack testPack(String name) throws Exception {
        return compile(Path.of(System.getProperty("afterglow.testpacks")).resolve(name), name);
    }

    @Test
    void theTerrainTestPackHasBothVertexVariantsAndABlockTable() throws Exception {
        CompiledPack pack = testPack("afterglow-terrain-test");
        GbufferProgram terrain = pack.gbufferPrograms().get(0);
        assertEquals(DrawKind.TERRAIN, terrain.kind());
        assertNotNull(terrain.quadFetchVertexSource());
        assertTrue(terrain.quadFetchVertexSource().contains("uniform samplerBuffer AfterglowQuads;"));
        assertFalse(terrain.vertexSource().contains("samplerBuffer"));
        assertTrue(terrain.readsBlockId());
        assertArrayEquals(new int[] {0, 1, 2, 3}, pack.gbufferTargets());
        assertEquals(101, pack.blockProperties().idFor("minecraft", "grass_block", Map.of()));
        assertEquals(102, pack.blockProperties().idFor("minecraft", "spruce_leaves", Map.of()));
        assertEquals(103, pack.blockProperties().idFor("minecraft", "tall_grass", Map.of("half", "upper")));
        assertEquals(0, pack.blockProperties().idFor("minecraft", "tall_grass", Map.of("half", "lower")));
    }

    @Test
    void bothTerrainVariantsCompileInEveryVanillaForm() throws Exception {
        GbufferProgram terrain = testPack("afterglow-terrain-test").gbufferPrograms().get(0);
        for (String vertex : List.of(terrain.vertexSource(), terrain.quadFetchVertexSource())) {
            for (String defines : List.of("", "#define MULTIDRAW_TERRAIN\n", "#define ALPHA_CUTOUT 0.5\n",
                    "#define MULTIDRAW_TERRAIN\n#define ALPHA_CUTOUT 0.1\n")) {
                String expanded = IncludeExpander.expand(PackCompiler.withDefines(vertex, defines), VanillaStandIns.INCLUDES);
                assertEquals(Optional.empty(), validator.validate(expanded, GlslRewriter.Stage.VERTEX, "terrain"), defines);
            }
        }
        // One fragment stage serves both vertex variants, so their outputs must sit at the same locations.
        assertEquals(locations(terrain.vertexSource()), locations(terrain.quadFetchVertexSource()));
        assertFalse(locations(terrain.vertexSource()).isEmpty());
    }

    static List<String> locations(String source) {
        return source.lines().map(String::strip).filter(l -> l.startsWith("layout(location = ") && l.contains(") out ")).toList();
    }

    @Test
    void earlierTestPacksNeedNoQuadFetchVariantOrBlockTable() throws Exception {
        CompiledPack gbuffers = testPack("afterglow-gbuffers-test");
        GbufferProgram terrain = gbuffers.gbufferPrograms().get(0);
        assertNotNull(terrain.quadFetchVertexSource(), "it reads gl_Normal");
        assertTrue(gbuffers.blockProperties().isEmpty());
        CompiledPack passthrough = testPack("afterglow-passthrough");
        assertNull(passthrough.gbufferPrograms().get(0).quadFetchVertexSource());
        assertFalse(passthrough.gbufferPrograms().get(0).readsBlockId());
        assertTrue(testPack("afterglow-test").blockProperties().isEmpty());
    }

    @Test
    void entityProgramsNeverGetAQuadFetchVariant() throws Exception {
        for (GbufferProgram program : testPack("afterglow-gbuffers-test").gbufferPrograms()) {
            if (program.kind() == DrawKind.ENTITY) {
                assertNull(program.quadFetchVertexSource());
                assertFalse(program.readsBlockId());
            }
        }
    }

    @Test
    void blockTableIsDroppedWhenNoTerrainProgramReadsTheId(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/block.properties"), "block.5=stone\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"), "void main() { gl_Position = ftransform(); }\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"), "void main() { gl_FragData[0] = vec4(1.0); }\n");
        assertTrue(compile(tmp, "p").blockProperties().isEmpty());
    }

    @Test
    void blockTableSurvivesWhenGbufferProgramsAreSkipped(@TempDir Path tmp) throws Exception {
        // Fallback from slice 2: broken gbuffer programs, working final. No terrain program runs, so no table.
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/block.properties"), "block.5=stone\n");
        Files.writeString(tmp.resolve("shaders/final.fsh"), "void main() { gl_FragColor = vec4(1.0); }\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"), "attribute vec4 mc_Entity;\nvoid main() { gl_Position = ftransform() * mc_Entity.x; }\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"), "void main() { gl_FragData[0] = nope; }\n");
        CompiledPack pack = compile(tmp, "p");
        assertNotNull(pack.gbufferError());
        assertTrue(pack.blockProperties().isEmpty());
    }

    // Packs often declare these attributes inside #ifdef blocks that are not taken.

    @Test
    void attributesDeclaredInsideAnUntakenIfdefStillCompile(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"),
            "#ifdef ADVANCED_MATERIALS\nattribute vec4 at_tangent;\nattribute vec4 mc_Entity;\nattribute vec2 mc_midTexCoord;\n#endif\n"
            + "varying vec3 n;\nvoid main() { n = gl_Normal; gl_Position = ftransform(); }\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"), "varying vec3 n;\nvoid main() { gl_FragData[0] = vec4(n, 1.0); }\n");
        CompiledPack pack = compile(tmp, "p");
        assertNull(pack.gbufferError());
        assertNotNull(pack.gbufferPrograms().get(0).quadFetchVertexSource());
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void aQuadFetchVariantThatDoesNotCompileFallsBackWithAWarning(@TempDir Path tmp) throws Exception {
        // The pack's own global collides with the texel buffer's name, which only the quad-fetch variant declares.
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"),
            "uniform float AfterglowQuads;\nvarying vec3 n;\nvoid main() { n = gl_Normal * AfterglowQuads; gl_Position = ftransform(); }\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"), "varying vec3 n;\nvoid main() { gl_FragData[0] = vec4(n, 1.0); }\n");
        CompiledPack pack = compile(tmp, "p");
        assertNull(pack.gbufferError());
        assertEquals(1, pack.gbufferPrograms().size());
        assertNull(pack.gbufferPrograms().get(0).quadFetchVertexSource());
        assertEquals(1, pack.warnings().size(), pack.warnings().toString());
        assertTrue(pack.warnings().get(0).contains("gbuffers_terrain"), pack.warnings().get(0));
    }
}
