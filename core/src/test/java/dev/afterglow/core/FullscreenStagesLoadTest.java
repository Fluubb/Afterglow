package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The prepare, begin, setup and fragment shadowcomp programs, as the loader reads them. */
class FullscreenStagesLoadTest {
    static final String TINT = DeferredLoadTest.TINT;
    static final String IMAGES = """
        image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
        image.copy_img = copy_sampler red_integer r16ui unsigned_int true false 8 8 8
        uniform.float.framemod2 = frameCounter % 2
        """;
    static final Map<String, String> WITH_IMAGES = Map.of(IrisFeatures.CUSTOM_IMAGES, "");

    static void write(Path root, String path, String text) throws Exception {
        ShadowCompileTest.write(root, path, text);
    }

    static ShaderPack load(Path root, Map<String, String> macros) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return ShaderPackLoader.load("p", files, new LoadContext("minecraft:overworld", Map.of(), macros));
        }
    }

    static List<String> computeNames(List<ShaderPack.ComputeSource> programs) {
        return programs.stream().map(ShaderPack.ComputeSource::name).toList();
    }

    static boolean warns(ShaderPack pack, String... parts) {
        return pack.warnings().stream().anyMatch(w -> java.util.Arrays.stream(parts).allMatch(w::contains));
    }

    @Test
    void prepareAndBeginProgramsLoadInNumericOrder(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/prepare1.fsh", TINT);
        write(tmp, "shaders/prepare.fsh", TINT);
        write(tmp, "shaders/world0/prepare2.fsh", TINT);
        write(tmp, "shaders/begin.fsh", TINT);
        write(tmp, "shaders/final.fsh", TINT);
        ShaderPack pack = load(tmp, Map.of());
        assertEquals(List.of("prepare", "prepare1", "prepare2"), DeferredLoadTest.names(pack.preparePrograms()));
        assertEquals(List.of("begin"), DeferredLoadTest.names(pack.beginFragmentPrograms()));
        assertEquals(List.of("final"), DeferredLoadTest.names(pack.programs()));
        assertEquals("world0", pack.folder(), "a prepare program from the folder counts as using it");
        assertTrue(pack.shadowcompFragmentPrograms().isEmpty());
        assertTrue(pack.setupPrograms().isEmpty());
    }

    @Test
    void aPackWithoutTheNewProgramsHasEmptyListsAndNoNewWarnings(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", TINT);
        ShaderPack pack = load(tmp, Map.of());
        assertTrue(pack.preparePrograms().isEmpty());
        assertTrue(pack.beginFragmentPrograms().isEmpty());
        assertTrue(pack.shadowcompFragmentPrograms().isEmpty());
        assertTrue(pack.setupPrograms().isEmpty());
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void aSwitchedOffPrepareProgramIsNotLoaded(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/shaders.properties", "program.prepare1.enabled = false\n");
        write(tmp, "shaders/prepare.fsh", TINT);
        write(tmp, "shaders/prepare1.fsh", TINT);
        write(tmp, "shaders/final.fsh", TINT);
        assertEquals(List.of("prepare"), DeferredLoadTest.names(load(tmp, Map.of()).preparePrograms()));
    }

    @Test
    void aPackWithOnlyPrepareProgramsDoesNotLoad(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/prepare.fsh", TINT);
        PackException e = assertThrows(PackException.class, () -> load(tmp, Map.of()));
        assertTrue(e.getMessage().contains("no deferred, composite, final or gbuffers programs"), e.getMessage());
    }

    @Test
    void shadowcompFragmentProgramsNeedAShadowProgram(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/shadowcomp.fsh", TINT);
        write(tmp, "shaders/final.fsh", TINT);
        ShaderPack without = load(tmp, Map.of());
        assertTrue(without.shadowcompFragmentPrograms().isEmpty());
        assertTrue(warns(without, "shadowcomp", "no shadow program"), without.warnings().toString());

        write(tmp, "shaders/shadow.vsh", ShadowCompileTest.VERTEX);
        write(tmp, "shaders/shadow.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        ShaderPack with = load(tmp, Map.of());
        assertEquals(List.of("shadowcomp"), DeferredLoadTest.names(with.shadowcompFragmentPrograms()));
        assertFalse(warns(with, "shadowcomp"), with.warnings().toString());
    }

    @Test
    void setupProgramsLoadWithImages(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/shaders.properties", IMAGES);
        write(tmp, "shaders/setup1.csh", ComputeCompileTest.COMPUTE);
        write(tmp, "shaders/setup.csh", ComputeCompileTest.COMPUTE);
        write(tmp, "shaders/final.fsh", TINT);
        assertEquals(List.of("setup", "setup1"), computeNames(load(tmp, WITH_IMAGES).setupPrograms()));

        ShaderPack off = load(tmp, Map.of());
        assertTrue(off.setupPrograms().isEmpty());
        assertTrue(off.warnings().stream().anyMatch(w -> w.startsWith("setup is not run")), off.warnings().toString());
    }

    @Test
    void prepareComputeProgramsAttachToTheirPass(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/shaders.properties", IMAGES);
        write(tmp, "shaders/prepare.fsh", TINT);
        write(tmp, "shaders/prepare.csh", ComputeCompileTest.COMPUTE);
        write(tmp, "shaders/prepare_b.csh", ComputeCompileTest.COMPUTE);
        write(tmp, "shaders/prepare_a.csh", ComputeCompileTest.COMPUTE);
        write(tmp, "shaders/prepare2_a.csh", ComputeCompileTest.COMPUTE);
        write(tmp, "shaders/final.fsh", TINT);
        ShaderPack pack = load(tmp, WITH_IMAGES);
        assertEquals(List.of("prepare", "prepare_a", "prepare_b"), computeNames(pack.passComputePrograms().get("prepare")));
        assertFalse(pack.passComputePrograms().containsKey("prepare2"));
        assertTrue(warns(pack, "prepare2_a is not run"), pack.warnings().toString());
    }

    @Test
    void aPrepareComputeProgramWithoutItsFragmentProgramIsNotRun(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/shaders.properties", IMAGES);
        write(tmp, "shaders/prepare.csh", ComputeCompileTest.COMPUTE);
        write(tmp, "shaders/final.fsh", TINT);
        ShaderPack pack = load(tmp, WITH_IMAGES);
        assertTrue(pack.passComputePrograms().isEmpty());
        assertTrue(warns(pack, "prepare is not run", "no prepare program"), pack.warnings().toString());
    }

    @Test
    void stageTexturesForPrepareAndBeginAreAccepted(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.write(tmp.resolve("shaders/tex.png"), PackTexturesTest.PNG);
        write(tmp, "shaders/shaders.properties",
            "texture.prepare.colortex5 = tex.png\ntexture.begin.colortex6 = tex.png\n");
        write(tmp, "shaders/prepare.fsh", TINT);
        write(tmp, "shaders/final.fsh", TINT);
        ShaderPack pack = load(tmp, Map.of());
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void aNewProgramThatCannotBeReadIsLeftOutAndThePackLoads(@TempDir Path tmp) throws Exception {
        String missing = "#include \"/lib/missing.glsl\"\n" + TINT;
        write(tmp, "shaders/prepare.fsh", missing);
        write(tmp, "shaders/begin.fsh", missing);
        write(tmp, "shaders/shadowcomp.fsh", missing);
        write(tmp, "shaders/shadow.vsh", ShadowCompileTest.VERTEX);
        write(tmp, "shaders/shadow.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        write(tmp, "shaders/final.fsh", TINT);
        ShaderPack pack = load(tmp, Map.of());
        assertTrue(pack.preparePrograms().isEmpty());
        assertTrue(pack.beginFragmentPrograms().isEmpty());
        assertTrue(pack.shadowcompFragmentPrograms().isEmpty());
        assertEquals(List.of("final"), DeferredLoadTest.names(pack.programs()));
        assertTrue(warns(pack, "prepare programs are not run"), pack.warnings().toString());
        assertTrue(warns(pack, "begin fragment programs are not run"), pack.warnings().toString());
        assertTrue(warns(pack, "shadowcomp fragment programs are not run"), pack.warnings().toString());
    }
}
