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

    @Test
    void aProgramCanBranchOnTheTaauMacro(@TempDir Path tmp) throws Exception {
        String branching = COMPOSITE.replace("void main() {",
            "#ifdef AFTERGLOW_TAAU\nconst float withTaau = 1.0;\n#else\nconst float withoutTaau = 1.0;\n#endif\nvoid main() {");
        for (boolean asked : new boolean[] {true, false}) {
            Path dir = tmp.resolve(asked ? "asked" : "not");
            Files.createDirectories(dir.resolve("shaders"));
            Files.writeString(dir.resolve("shaders/composite.fsh"), branching);
            Files.writeString(dir.resolve("shaders/shaders.properties"), asked ? "afterglow.pass.taau=true\n" : "");
            try (PackFiles files = PackFiles.open(dir); ShadercValidator validator = new ShadercValidator()) {
                String source = PackCompiler.compile(ShaderPackLoader.load("p", files), validator)
                    .programs().get(0).fragmentSource();
                assertEquals(asked, source.contains("withTaau"), source);
                assertEquals(!asked, source.contains("withoutTaau"), source);
            }
        }
    }

    static PackCompiler.CompiledPack compileWithImages(Path dir, String properties) throws Exception {
        Files.createDirectories(dir.resolve("shaders"));
        Files.writeString(dir.resolve("shaders/final.fsh"), COMPOSITE);
        Files.writeString(dir.resolve("shaders/shaders.properties"), properties);
        LoadContext context = new LoadContext("minecraft:overworld", java.util.Map.of(),
            java.util.Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        try (PackFiles files = PackFiles.open(dir); ShadercValidator validator = new ShadercValidator()) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files, context), validator);
        }
    }

    static final String BLOOM = "image.bloom_img = bloom_sampler rgba rgba16f half_float false true 0.5 0.5\n"
        + "afterglow.pass.bloom=true\nafterglow.pass.bloom.output=bloom_img\n";

    @Test
    void passMacrosAreDefinedForKeptRequests(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack compiled = compileWithImages(tmp, BLOOM);
        assertTrue(compiled.programs().get(0).fragmentSource().contains("#define AFTERGLOW_PASS_BLOOM"));
        assertFalse(compiled.programs().get(0).fragmentSource().contains("AFTERGLOW_PASS_EXPOSURE"));
    }

    @Test
    void aPassThatIsDroppedGetsNoMacro(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack none = compileWithImages(tmp.resolve("none"), "");
        assertFalse(none.programs().get(0).fragmentSource().contains("AFTERGLOW_PASS_"));
        PackCompiler.CompiledPack dropped = compileWithImages(tmp.resolve("dropped"),
            BLOOM.replace("rgba16f half_float", "rgba8 unsigned_byte"));
        assertFalse(dropped.programs().get(0).fragmentSource().contains("AFTERGLOW_PASS_"));
    }

    @Test
    void aProgramCanBranchOnAPassMacro(@TempDir Path tmp) throws Exception {
        String branching = COMPOSITE.replace("void main() {",
            "#ifdef AFTERGLOW_PASS_BLOOM\nconst float withBloom = 1.0;\n#else\nconst float withoutBloom = 1.0;\n#endif\nvoid main() {");
        for (boolean asked : new boolean[] {true, false}) {
            Path dir = tmp.resolve(asked ? "asked" : "not");
            Files.createDirectories(dir.resolve("shaders"));
            Files.writeString(dir.resolve("shaders/final.fsh"), branching);
            Files.writeString(dir.resolve("shaders/shaders.properties"), asked ? BLOOM : "");
            LoadContext context = new LoadContext("minecraft:overworld", java.util.Map.of(),
                java.util.Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
            try (PackFiles files = PackFiles.open(dir); ShadercValidator validator = new ShadercValidator()) {
                String source = PackCompiler.compile(ShaderPackLoader.load("p", files, context), validator)
                    .programs().get(0).fragmentSource();
                assertEquals(asked, source.contains("withBloom"), source);
                assertEquals(!asked, source.contains("withoutBloom"), source);
            }
        }
    }
}
