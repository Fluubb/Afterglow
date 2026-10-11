package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GbufferTexturesPackTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-gbuffer-textures-test");

    @Test
    void theGbufferTexturesTestPackLoadsAndCompiles() throws Exception {
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
            assertNotNull(pack.textures().noise());
            assertEquals(Set.of(4), pack.textures().forStage("gbuffers").keySet());

            CompiledPack compiled = PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES);
            assertNull(compiled.gbufferError());
            assertTrue(compiled.warnings().isEmpty(), compiled.warnings().toString());
            assertEquals(1, compiled.gbufferPrograms().size());
            GbufferProgram terrain = compiled.gbufferPrograms().get(0);
            assertEquals(DrawKind.TERRAIN, terrain.kind());
            assertEquals(Set.of("Sampler0", "noisetex", "colortex4", "colortex5"), Set.copyOf(terrain.samplers()));
            assertEquals(2, compiled.programs().size(), "composite fills colortex5 for the next frame, final shows the result");
            assertArrayEquals(new int[] {0}, compiled.gbufferTargets());
        }
    }
}
