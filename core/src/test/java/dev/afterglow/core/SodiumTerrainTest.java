package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SodiumTerrainTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static GbufferProgram terrain() throws Exception {
        String name = "afterglow-terrain-test";
        try (PackFiles files = PackFiles.open(java.nio.file.Path.of(System.getProperty("afterglow.testpacks")).resolve(name))) {
            return PackCompiler.compile(ShaderPackLoader.load(name, files), validator, VanillaStandIns.INCLUDES)
                .gbufferPrograms().get(0);
        }
    }

    static Optional<String> validate(String source, GlslRewriter.Stage stage, String defines) {
        String expanded = IncludeExpander.expand(PackCompiler.withDefines(source, defines), VanillaStandIns.INCLUDES);
        return validator.validate(expanded, stage, "sodium terrain");
    }

    @Test
    void bothVertexVariantsCompileOverSodiumsVertexInBothForms() throws Exception {
        GbufferProgram terrain = terrain();
        for (String vertex : List.of(terrain.vertexSource(), terrain.quadFetchVertexSource())) {
            String sodium = VertexLayout.forSodium(vertex);
            // The validator compiles for Vulkan and defines VULKAN itself, as the game does on that backend.
            for (String defines : List.of("", "#define ALPHA_CUTOUT 0.5\n")) {
                assertEquals(Optional.empty(), validate(sodium, GlslRewriter.Stage.VERTEX, defines), defines);
            }
        }
    }

    @Test
    void nothingOfTheGamesOwnTerrainIsLeftInTheVertexStage() throws Exception {
        String sodium = VertexLayout.forSodium(terrain().quadFetchVertexSource());
        assertFalse(sodium.contains("#include <minecraft:"), sodium);
        assertFalse(sodium.contains("AfterglowQuads"));
        assertFalse(sodium.contains("gl_VertexIndex"));
        assertFalse(sodium.contains("ChunkPosition"));
        assertTrue(sodium.contains("a_AfterglowNormal"));
        // The pack's outputs stay where the fragment stage expects them.
        assertEquals(TerrainCompileTest.locations(terrain().vertexSource()), TerrainCompileTest.locations(sodium));
    }

    @Test
    void theFragmentStageReadsSodiumsAtlasAndUniforms() throws Exception {
        String sodium = VertexLayout.forSodium(terrain().fragmentSource());
        assertEquals(Optional.empty(), validate(sodium, GlslRewriter.Stage.FRAGMENT, "#define ALPHA_CUTOUT 0.5\n"));
        assertEquals(Optional.empty(), validate(sodium, GlslRewriter.Stage.FRAGMENT, ""));
        assertFalse(sodium.contains("terrainglobals"));
        assertTrue(sodium.startsWith("#version"));
        assertTrue(sodium.contains("#define Sampler0 u_BlockTex"));
    }

    @Test
    void aSourceThatIsNotATerrainProgramsIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> VertexLayout.forSodium("#version 450\nvoid main() {}\n"));
    }
}
