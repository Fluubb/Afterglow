package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TaauMacroTest {
    static final String COMPOSITE = "#version 120\nuniform sampler2D colortex0;\nuniform vec2 afterglowJitter;\n"
        + "varying vec2 texcoord;\n/* DRAWBUFFERS:0 */\n"
        + "void main() { gl_FragData[0] = texture2D(colortex0, texcoord + afterglowJitter * 0.0); }\n";

    static PackCompiler.CompiledPack compile(Path dir, String properties) throws Exception {
        Files.createDirectories(dir.resolve("shaders"));
        Files.writeString(dir.resolve("shaders/composite.fsh"), COMPOSITE);
        Files.writeString(dir.resolve("shaders/shaders.properties"), properties);
        try (PackFiles files = PackFiles.open(dir); ShadercValidator validator = new ShadercValidator()) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator);
        }
    }

    @Test
    void aPackThatAsksGetsTheMacroAndTheUniform(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack compiled = compile(tmp, "afterglow.pass.taau=true\n");
        assertTrue(compiled.programs().get(0).fragmentSource().contains("#define AFTERGLOW_TAAU"));
        assertTrue(compiled.programs().get(0).usesUniformBlock());
        assertFalse(compiled.unknownUniforms().contains("afterglowJitter"));
    }

    @Test
    void aPackThatDoesNotAskGetsNoMacro(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack compiled = compile(tmp, "");
        assertFalse(compiled.programs().get(0).fragmentSource().contains("AFTERGLOW_TAAU"));
    }
}
