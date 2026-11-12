package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.CompiledProgram;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The prepare, begin, setup and fragment shadowcomp programs, as the compiler turns them out. */
class FullscreenStagesCompileTest {
    static final String TINT = DeferredLoadTest.TINT;
    static final String BROKEN = "void main() { nonsense }\n";
    static final String HALVE = "uniform sampler2D shadowcolor0;\nvarying vec2 texcoord;\n/* DRAWBUFFERS:0 */\n"
        + "void main() { gl_FragData[0] = texture2D(shadowcolor0, texcoord) * 0.5; }\n";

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
        ShadowCompileTest.write(root, path, text);
    }

    static CompiledPack compile(Path root, Map<String, String> macros) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            ShaderPack pack = ShaderPackLoader.load("p", files, new LoadContext("minecraft:overworld", Map.of(), macros));
            return PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES);
        }
    }

    static List<String> names(List<CompiledProgram> programs) {
        return programs.stream().map(CompiledProgram::name).toList();
    }

    @Test
    void prepareAndBeginCompile(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/prepare.fsh", DeferredLoadTest.TWO_TARGETS);
        write(tmp, "shaders/begin.fsh", TINT.replace("DRAWBUFFERS:0", "DRAWBUFFERS:7"));
        write(tmp, "shaders/final.fsh", TINT);
        CompiledPack c = compile(tmp, Map.of());
        assertNull(c.prepareError(), c.prepareError());
        assertEquals(List.of("prepare"), names(c.preparePrograms()));
        assertEquals(List.of("begin"), names(c.beginFragmentPrograms()));
        assertArrayEquals(new int[] {0, 5}, c.preparePrograms().get(0).drawBuffers());
        assertArrayEquals(new int[] {0, 5, 7}, c.prepareTargets());
    }

    @Test
    void aPackWithoutTheNewProgramsCompilesAsBefore(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", TINT);
        CompiledPack c = compile(tmp, Map.of());
        assertTrue(c.preparePrograms().isEmpty());
        assertTrue(c.beginFragmentPrograms().isEmpty());
        assertTrue(c.setupPrograms().isEmpty());
        assertTrue(c.shadowcompFragmentPrograms().isEmpty());
        assertEquals(0, c.prepareTargets().length);
        assertNull(c.prepareError());
        assertNull(c.setupError());
        assertNull(c.shadowcompFragmentError());
        assertTrue(c.warnings().isEmpty(), c.warnings().toString());
    }

    @Test
    void aBrokenPrepareLeavesThePackRunning(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/prepare.fsh", BROKEN);
        write(tmp, "shaders/begin.fsh", "/*\nconst int colortex9Format = RGBA16F;\n*/\n" + TINT);
        write(tmp, "shaders/final.fsh", TINT);
        CompiledPack c = compile(tmp, Map.of());
        assertNotNull(c.prepareError());
        assertTrue(c.prepareError().contains("prepare"), c.prepareError());
        assertTrue(c.preparePrograms().isEmpty());
        assertTrue(c.beginFragmentPrograms().isEmpty(), "begin and prepare stand or fall together");
        assertEquals(0, c.prepareTargets().length);
        assertEquals(List.of("final"), names(c.programs()));
        assertFalse(c.formats().containsKey(9), "a stage that is left out asks for no buffer formats");
    }

    @Test
    void prepareFormatsCount(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/prepare.fsh", "/*\nconst int colortex5Format = RGBA16F;\n*/\n" + DeferredLoadTest.TWO_TARGETS);
        write(tmp, "shaders/final.fsh", TINT);
        assertEquals(BufferFormat.RGBA16_FLOAT, compile(tmp, Map.of()).formats().get(5));
    }

    @Test
    void setupCompiles(@TempDir Path tmp) throws Exception {
        ComputeCompileTest.pack(tmp, false);
        write(tmp, "shaders/setup.csh", ComputeCompileTest.COMPUTE);
        CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.setupError(), c.setupError());
        assertEquals(1, c.setupPrograms().size());
        assertEquals("setup", c.setupPrograms().get(0).name());
        assertTrue(c.computePrograms().isEmpty(), "setup programs are not shadowcomp programs");
        assertTrue(c.beginPrograms().isEmpty(), "setup programs are not begin programs");
    }

    @Test
    void aBrokenSetupLeavesThePackRunning(@TempDir Path tmp) throws Exception {
        ComputeCompileTest.pack(tmp, false);
        write(tmp, "shaders/setup.csh", "#version 430\nlayout (local_size_x = 1) in;\nvoid main() { nonsense }\n");
        CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNotNull(c.setupError());
        assertTrue(c.setupPrograms().isEmpty());
        assertEquals(List.of("final"), names(c.programs()));
    }

    @Test
    void prepareComputeProgramsCompileUnderTheirPass(@TempDir Path tmp) throws Exception {
        ComputeCompileTest.pack(tmp, false);
        write(tmp, "shaders/prepare.fsh", TINT);
        write(tmp, "shaders/prepare.csh", ComputeCompileTest.COMPUTE);
        write(tmp, "shaders/prepare_a.csh", ComputeCompileTest.COMPUTE);
        CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.passComputeError(), c.passComputeError());
        assertEquals(List.of("prepare", "prepare_a"),
            c.passComputePrograms().get("prepare").stream().map(PackCompiler.ComputeProgram::name).toList());
    }

    @Test
    void theSamplerBudgetCountsPrepare(@TempDir Path tmp) throws Exception {
        StringBuilder source = new StringBuilder("#version 120\nvarying vec2 texcoord;\n");
        StringBuilder sum = new StringBuilder("vec4(0.0)");
        for (int i = 0; i < 13; i++) {
            source.append("uniform sampler2D colortex").append(i).append(";\n");
            sum.append(" + texture2D(colortex").append(i).append(", texcoord)");
        }
        source.append("/* DRAWBUFFERS:4 */\nvoid main() { gl_FragData[0] = ").append(sum).append("; }\n");
        write(tmp, "shaders/prepare.fsh", source.toString());
        write(tmp, "shaders/final.fsh", TINT);
        CompiledPack c = compile(tmp, Map.of());
        assertNull(c.prepareError(), c.prepareError());
        assertTrue(SamplerBudget.firstOver(c, 12).orElse("").startsWith("prepare samples 13"),
            SamplerBudget.firstOver(c, 12).toString());
    }

    @Test
    void shadowcompFragmentCompiles(@TempDir Path tmp) throws Exception {
        ComputeCompileTest.pack(tmp, false);
        write(tmp, "shaders/shadowcomp.fsh", HALVE);
        write(tmp, "shaders/shadowcomp1.fsh", HALVE.replace("DRAWBUFFERS:0", "DRAWBUFFERS:1"));
        CompiledPack c = compile(tmp, Map.of());
        assertNull(c.shadowcompFragmentError(), c.shadowcompFragmentError());
        assertEquals(List.of("shadowcomp", "shadowcomp1"), names(c.shadowcompFragmentPrograms()));
        assertArrayEquals(new int[] {0}, c.shadowcompFragmentPrograms().get(0).drawBuffers());
        assertArrayEquals(new int[] {1}, c.shadowcompFragmentPrograms().get(1).drawBuffers());
        assertEquals(List.of("shadowcolor0"), c.shadowcompFragmentPrograms().get(0).samplers());
        assertEquals(0, c.prepareTargets().length, "shadow colour targets are not colour buffers");
    }

    @Test
    void shadowcompFragmentMayNotWriteShadowcolor2(@TempDir Path tmp) throws Exception {
        ComputeCompileTest.pack(tmp, false);
        write(tmp, "shaders/shadowcomp.fsh", HALVE.replace("DRAWBUFFERS:0", "DRAWBUFFERS:2"));
        CompiledPack c = compile(tmp, Map.of());
        assertNotNull(c.shadowcompFragmentError());
        assertTrue(c.shadowcompFragmentError().contains("Afterglow has shadowcolor0 and shadowcolor1"),
            c.shadowcompFragmentError());
        assertTrue(c.shadowcompFragmentPrograms().isEmpty());
        assertNotNull(c.shadowProgram(), "the shadow pass itself still runs");
    }

    @Test
    void shadowcompFragmentFormatsAreNotColourBufferFormats(@TempDir Path tmp) throws Exception {
        ComputeCompileTest.pack(tmp, false);
        write(tmp, "shaders/shadowcomp.fsh", "/*\nconst int colortex6Format = RGBA16F;\n*/\n" + HALVE);
        CompiledPack c = compile(tmp, Map.of());
        assertNull(c.shadowcompFragmentError(), c.shadowcompFragmentError());
        assertEquals(1, c.shadowcompFragmentPrograms().size());
    }

    @Test
    void shadowcompFragmentIsDroppedWithABrokenShadowProgram(@TempDir Path tmp) throws Exception {
        ComputeCompileTest.pack(tmp, false);
        write(tmp, "shaders/shadow.fsh", BROKEN);
        write(tmp, "shaders/shadowcomp.fsh", HALVE);
        CompiledPack c = compile(tmp, Map.of());
        assertNotNull(c.shadowError());
        assertTrue(c.shadowcompFragmentPrograms().isEmpty());
        assertNull(c.shadowcompFragmentError());
        assertTrue(c.warnings().stream().anyMatch(w -> w.contains("shadowcomp") && w.contains("shadow program")),
            c.warnings().toString());
    }

    @Test
    void theTestPackCompiles() throws Exception {
        CompiledPack c = compile(Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-prepare-test"), Map.of());
        assertNull(c.prepareError(), c.prepareError());
        assertEquals(List.of("prepare"), names(c.preparePrograms()));
        assertEquals(List.of("begin"), names(c.beginFragmentPrograms()));
        assertEquals(List.of("final"), names(c.programs()));
        assertArrayEquals(new int[] {4, 5}, c.prepareTargets());
        assertTrue(c.warnings().isEmpty(), c.warnings().toString());
    }

    @Test
    void theSetupTestPackCompiles() throws Exception {
        CompiledPack c = compile(Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-setup-test"),
            Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.setupError(), c.setupError());
        assertNull(c.prepareError(), c.prepareError());
        assertNull(c.shadowError(), c.shadowError());
        assertNull(c.shadowcompFragmentError(), c.shadowcompFragmentError());
        assertNull(c.passComputeError(), c.passComputeError());
        assertEquals(List.of("setup"), c.setupPrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
        assertEquals(List.of("prepare"), names(c.preparePrograms()));
        assertEquals(List.of("prepare", "prepare_a"),
            c.passComputePrograms().get("prepare").stream().map(PackCompiler.ComputeProgram::name).toList());
        assertEquals(List.of("shadowcomp", "shadowcomp1"), names(c.shadowcompFragmentPrograms()));
        assertTrue(c.warnings().isEmpty(), c.warnings().toString());
    }

    @Test
    void aBrokenPrepareComputeProgramCostsOnlyThePrepareStage(@TempDir Path tmp) throws Exception {
        ComputeCompileTest.pack(tmp, false);
        write(tmp, "shaders/prepare.fsh", TINT);
        write(tmp, "shaders/prepare_a.csh", "#version 430\nlayout (local_size_x = 1) in;\nvoid main() { nonsense }\n");
        write(tmp, "shaders/composite.fsh", TINT);
        write(tmp, "shaders/composite_a.csh", ComputeCompileTest.COMPUTE);
        CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.passComputeError(), c.passComputeError());
        assertEquals(java.util.Set.of("composite"), c.passComputePrograms().keySet());
        assertNotNull(c.prepareError());
        assertTrue(c.preparePrograms().isEmpty());
    }

    @Test
    void aBrokenPrepareTakesItsComputeProgramsWithIt(@TempDir Path tmp) throws Exception {
        ComputeCompileTest.pack(tmp, false);
        write(tmp, "shaders/prepare.fsh", BROKEN);
        write(tmp, "shaders/prepare_a.csh", ComputeCompileTest.COMPUTE);
        CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNotNull(c.prepareError());
        assertNull(c.passComputeError(), c.passComputeError());
        assertFalse(c.passComputePrograms().containsKey("prepare"));
    }
}
