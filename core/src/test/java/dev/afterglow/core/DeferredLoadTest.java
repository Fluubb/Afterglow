package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeferredLoadTest {
    static final String TINT = "#version 120\nuniform sampler2D colortex0;\nvarying vec2 texcoord;\n/* DRAWBUFFERS:0 */\n"
        + "void main() { gl_FragData[0] = texture2D(colortex0, texcoord) * vec4(1.0, 0.5, 0.5, 1.0); }\n";
    static final String TWO_TARGETS = "#version 120\nuniform sampler2D colortex0;\nvarying vec2 texcoord;\n/* DRAWBUFFERS:05 */\n"
        + "void main() { gl_FragData[0] = texture2D(colortex0, texcoord); gl_FragData[1] = vec4(1.0); }\n";

    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static List<String> names(List<ShaderPack.ProgramSource> programs) {
        return programs.stream().map(ShaderPack.ProgramSource::name).toList();
    }

    @Test
    void deferredProgramsAreAStageOfTheirOwnInNumericOrder(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/world0"));
        Files.writeString(tmp.resolve("shaders/deferred1.fsh"), TINT);
        Files.writeString(tmp.resolve("shaders/deferred.fsh"), TINT);
        Files.writeString(tmp.resolve("shaders/world0/deferred2.fsh"), TINT);
        Files.writeString(tmp.resolve("shaders/composite.fsh"), TINT);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(List.of("deferred", "deferred1", "deferred2"), names(pack.deferredPrograms()));
            assertEquals(List.of("composite"), names(pack.programs()));
            assertEquals("world0", pack.folder(), "a deferred program from the folder counts as using it");
        }
    }

    @Test
    void aPackWithOnlyDeferredProgramsLoadsAndCompiles(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/deferred.fsh"), TWO_TARGETS);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            CompiledPack compiled = PackCompiler.compile(pack, validator);
            assertTrue(compiled.programs().isEmpty());
            assertEquals(1, compiled.deferredPrograms().size());
            assertArrayEquals(new int[] {0, 5}, compiled.deferredPrograms().get(0).drawBuffers());
            assertEquals(List.of("colortex0"), compiled.deferredPrograms().get(0).samplers());
        }
    }

    @Test
    void aDeferredProgramThatDoesNotCompileFailsThePackWithItsLine(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/deferred.fsh"), "#version 120\nvoid main() {\n  nope;\n}\n");
        Files.writeString(tmp.resolve("shaders/composite.fsh"), TINT);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            PackException e = assertThrows(PackException.class, () -> PackCompiler.compile(pack, validator));
            assertTrue(e.getMessage().contains("shaders/deferred.fsh:3"), e.getMessage());
        }
    }

    @Test
    void packsWithoutDeferredProgramsHaveNone(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), TINT);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertTrue(pack.deferredPrograms().isEmpty());
            assertTrue(PackCompiler.compile(pack, validator).deferredPrograms().isEmpty());
        }
    }
}
