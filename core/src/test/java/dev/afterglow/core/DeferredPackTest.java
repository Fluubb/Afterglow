package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.CompiledProgram;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DeferredPackTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-deferred-test");

    @Test
    void theDeferredTestPackLoadsAndCompilesWithItsTextures() throws Exception {
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack pack = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of(), Map.of("MC_VERSION", "260300")));
            assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
            assertEquals("shaders/tex/noise.png", pack.textures().noise().path());
            assertTrue(pack.textures().noise().png().length > 50, "a real PNG, not an empty file");
            assertEquals(Set.of(4), pack.textures().forStage("composite").keySet());

            CompiledPack compiled = PackCompiler.compile(pack, validator);
            assertEquals(1, compiled.deferredPrograms().size());
            assertEquals(1, compiled.programs().size());
            CompiledProgram deferred = compiled.deferredPrograms().get(0);
            assertEquals("deferred", deferred.name());
            assertEquals(List.of("colortex0"), deferred.samplers());
            CompiledProgram composite = compiled.programs().get(0);
            assertEquals(List.of("colortex0", "colortex4", "noisetex", "depthtex0", "depthtex1"), composite.samplers());
            assertTrue(composite.usesUniformBlock(), "it reads gl_Fog");
            assertTrue(compiled.unknownUniforms().isEmpty());
        }
    }
}
