package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.CompiledProgram;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PackCompilerTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static CompiledPack compile(String packName) throws Exception {
        Path dir = Path.of(System.getProperty("afterglow.testpacks"), packName);
        try (PackFiles files = PackFiles.open(dir)) {
            return PackCompiler.compile(ShaderPackLoader.load(packName, files), validator);
        }
    }

    @Test
    void validatorAcceptsTheDefaultVertexShader() {
        assertEquals(Optional.empty(), validator.validate(GlslRewriter.DEFAULT_VERTEX, GlslRewriter.Stage.VERTEX, "default"));
    }

    @Test
    void validatorReportsErrorsWithALine() {
        Optional<String> error = validator.validate("#version 330\nvoid main() {\n  nope;\n}\n", GlslRewriter.Stage.FRAGMENT, "bad");
        assertTrue(error.isPresent());
        assertTrue(error.get().contains(":3:"), error.get());
    }

    @Test
    void validatorTakesSourcesLargerThanTheNativeStack() {
        // A published pack's program is hundreds of kilobytes once its includes are expanded.
        String padding = "// padding padding padding padding padding padding padding padding\n".repeat(8000);
        String big = GlslRewriter.DEFAULT_VERTEX + padding;
        assertTrue(big.length() > 500_000);
        assertEquals(Optional.empty(), validator.validate(big, GlslRewriter.Stage.VERTEX, "big"));
        Optional<String> error = validator.validate("#version 330\n" + padding + "void main() {\n  nope;\n}\n",
            GlslRewriter.Stage.FRAGMENT, "bigbad");
        assertTrue(error.isPresent() && error.get().contains(":8003:"), error.toString());
    }

    @Test
    void theTestPackCompilesToSpirV() throws Exception {
        CompiledPack pack = compile("afterglow-test");
        assertEquals(List.of("composite", "composite1", "composite2", "final"),
            pack.programs().stream().map(CompiledProgram::name).toList());
        assertTrue(pack.unknownUniforms().isEmpty());
        assertEquals(BufferFormat.RGBA16_FLOAT, pack.formats().get(1));

        CompiledProgram composite = pack.programs().get(0);
        assertArrayEquals(new int[] {0, 1}, composite.drawBuffers());
        assertEquals(List.of("colortex0", "depthtex0"), composite.samplers());
        assertTrue(composite.usesUniformBlock());
        assertFalse(composite.isFinal());

        CompiledProgram blur = pack.programs().get(1);
        assertEquals(GlslRewriter.DEFAULT_VERTEX, blur.vertexSource());

        CompiledProgram last = pack.programs().get(3);
        assertTrue(last.isFinal());
        assertArrayEquals(new int[] {0}, last.drawBuffers());
        assertEquals(List.of("colortex0", "colortex1"), last.samplers());
    }

    @Test
    void theBrokenPackFailsNamingTheIncludedFileAndLine() throws Exception {
        PackException e = assertThrows(PackException.class, () -> compile("afterglow-broken"));
        assertEquals("shaders/lib/broken.glsl", e.file());
        assertEquals(2, e.line());
        assertTrue(e.getMessage().contains("notDeclaredAnywhere"), e.getMessage());
    }

    @Test
    void aValidatorErrorWithoutALineStillFails() throws Exception {
        Path dir = Path.of(System.getProperty("afterglow.testpacks"), "afterglow-test");
        try (PackFiles files = PackFiles.open(dir)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            PackException e = assertThrows(PackException.class,
                () -> PackCompiler.compile(pack, (source, stage, name) -> Optional.of("link failed")));
            assertTrue(e.getMessage().contains("link failed"));
        }
    }

    @Test
    void validatorIsAsStrictAsTheGameCompiler() {
        // 26.3 compiles for Vulkan 1.2 without auto-mapped locations; the validator must reject the same input.
        try (ShadercValidator validator = new ShadercValidator()) {
            Optional<String> error = validator.validate(
                "#version 330\nout vec2 uv;\nvoid main() { uv = vec2(0.0); gl_Position = vec4(0.0); }",
                GlslRewriter.Stage.VERTEX, "strict");
            assertTrue(error.isPresent());
            assertTrue(error.get().contains("location"), error.get());
        }
    }
}
