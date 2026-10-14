package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShadowCompileTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-shadow-test");
    static final String VERTEX = "void main() { gl_Position = ftransform(); }\n";
    static final String FINAL = "uniform sampler2D colortex0;\nvoid main() { gl_FragColor = texture2D(colortex0, vec2(0.5)); }\n";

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
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static CompiledPack compile(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    @Test
    void theTestPackCompilesWithItsShadowProgram() throws Exception {
        CompiledPack pack = compile(PACK);
        assertNull(pack.gbufferError());
        assertNull(pack.shadowError());
        GbufferProgram shadow = pack.shadowProgram();
        assertEquals("shadow", shadow.programName());
        assertEquals(DrawKind.TERRAIN, shadow.kind());
        assertArrayEquals(new int[] {0}, shadow.drawBuffers());
        assertEquals(List.of("Sampler0"), shadow.samplers());
        assertTrue(shadow.readsBlockId());
        assertEquals(2048, pack.shadow().resolution());
        assertEquals(96f, pack.shadow().distance());
        assertEquals(-30f, pack.shadow().sunPathRotation());
        assertTrue(pack.shadow().hardwareFiltering());
        // The pack's own clip position is in the legacy convention; the backend's is applied after its main.
        assertTrue(shadow.vertexSource().contains("AFTERGLOW_Z_ZERO_TO_ONE"), shadow.vertexSource());
        GbufferProgram terrain = pack.gbufferPrograms().get(0);
        assertTrue(terrain.samplers().containsAll(List.of("shadowtex0", "shadowtex1", "shadowcolor0")), terrain.samplers().toString());
        assertTrue(terrain.fragmentSource().contains("#define AFTERGLOW_SHADOW_LINEAR"), "linear filtering was asked for");
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void theShadowVertexStageCompilesForBothDepthRanges() throws Exception {
        GbufferProgram shadow = compile(PACK).shadowProgram();
        for (String defines : List.of("", "#define AFTERGLOW_Z_ZERO_TO_ONE\n", "#define MULTIDRAW_TERRAIN\n#define AFTERGLOW_Z_ZERO_TO_ONE\n")) {
            String source = IncludeExpander.expand(PackCompiler.withDefines(shadow.vertexSource(), defines), VanillaStandIns.INCLUDES);
            assertEquals(java.util.Optional.empty(), validator.validate(source, GlslRewriter.Stage.VERTEX, "shadow"), defines);
        }
    }

    @Test
    void theShadowProgramCompilesOverTheEntityVertex() throws Exception {
        GbufferProgram shadow = compile(PACK).shadowProgram();
        String vertex = VertexLayout.forEntityShadow(shadow.vertexSource());
        String fragment = VertexLayout.forEntityShadow(shadow.fragmentSource());
        assertFalse(vertex.contains("terrainglobals") || vertex.contains("ChunkPosition"), vertex);
        assertTrue(vertex.contains("in vec3 Normal;"));
        assertFalse(fragment.contains("terrainglobals"), fragment);
        for (String defines : List.of("", "#define AFTERGLOW_Z_ZERO_TO_ONE\n")) {
            String source = IncludeExpander.expand(PackCompiler.withDefines(vertex, defines), VanillaStandIns.INCLUDES);
            assertEquals(java.util.Optional.empty(), validator.validate(source, GlslRewriter.Stage.VERTEX, "entity shadow"), defines);
        }
        for (String defines : List.of("", "#define ALPHA_CUTOUT 0.1\n")) {
            String source = IncludeExpander.expand(PackCompiler.withDefines(fragment, defines), VanillaStandIns.INCLUDES);
            assertEquals(java.util.Optional.empty(), validator.validate(source, GlslRewriter.Stage.FRAGMENT, "entity shadow"), defines);
        }
        assertThrows(IllegalArgumentException.class, () -> VertexLayout.forEntityShadow("#version 450\nvoid main() {}\n"));
    }

    @Test
    void aPackWithoutAShadowProgramCompilesAsBeforeAndWarnsAboutShadowSamplers(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", """
            uniform sampler2DShadow shadowtex1;
            uniform sampler2D shadowcolor0;
            void main() { gl_FragColor = shadow2D(shadowtex1, vec3(0.5)) + texture2D(shadowcolor0, vec2(0.5)); }
            """);
        CompiledPack pack = compile(tmp);
        assertNull(pack.shadowProgram());
        assertNull(pack.shadowError());
        assertEquals(ShadowSettings.DEFAULT, pack.shadow());
        assertEquals(2, pack.warnings().size(), pack.warnings().toString());
        assertTrue(pack.warnings().stream().allMatch(w -> w.contains("final") && w.contains("no shadow pass") && w.contains("fully lit")),
            pack.warnings().toString());
    }

    @Test
    void theShadowProgramCannotSampleTheShadowMap(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", FINAL);
        write(tmp, "shaders/gbuffers_terrain.vsh", VERTEX);
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh",
            "uniform sampler2D shadowtex0;\nvoid main() { gl_FragData[0] = texture2D(shadowtex0, vec2(0.5)); }\n");
        CompiledPack pack = compile(tmp);
        // The rest of the pack still runs; its shadow pass is skipped and says why.
        assertNull(pack.shadowProgram());
        assertTrue(pack.shadowError().contains("shadowtex0") && pack.shadowError().contains("shadow pass is writing"), pack.shadowError());
        assertEquals(1, pack.gbufferPrograms().size());
    }

    @Test
    void aShadowProgramThatDoesNotCompileIsReportedWithItsFileAndLine(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", FINAL);
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh", "void main() {\n  gl_FragData[0] = nonsense;\n}\n");
        CompiledPack pack = compile(tmp);
        assertNull(pack.shadowProgram());
        assertTrue(pack.shadowError().contains("shadow.fsh:2"), pack.shadowError());
        assertTrue(pack.shadowError().contains("nonsense"), pack.shadowError());
    }

    @Test
    void theShadowProgramHasTwoColourTargetsAndNoMore(@TempDir Path a, @TempDir Path b) throws Exception {
        for (Path root : List.of(a, b)) {
            write(root, "shaders/final.fsh", FINAL);
            write(root, "shaders/shadow.vsh", VERTEX);
        }
        write(a, "shaders/shadow.fsh", "/* DRAWBUFFERS:01 */\nvoid main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(0.5); }\n");
        assertArrayEquals(new int[] {0, 1}, compile(a).shadowProgram().drawBuffers());
        write(b, "shaders/shadow.fsh", "/* DRAWBUFFERS:02 */\nvoid main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(0.5); }\n");
        assertTrue(compile(b).shadowError().contains("shadowcolor2"), compile(b).shadowError());
    }

    @Test
    void aBadShadowResolutionFailsThePack(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "const int shadowMapResolution = 16384;\n" + FINAL);
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        PackException e = assertThrows(PackException.class, () -> compile(tmp));
        assertTrue(e.getMessage().contains("shadowMapResolution"), e.getMessage());
    }

    @Test
    void badShadowSettingsDoNotStopAPackThatHasNoShadowPass(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", """
            const int shadowMapResolution = 16384;
            /* const int shadowcolor0Format = RGBA7; */
            uniform sampler2D colortex0;
            void main() { gl_FragColor = texture2D(colortex0, vec2(0.5)); }
            """);
        CompiledPack pack = compile(tmp);
        assertNull(pack.shadowProgram());
        assertEquals(ShadowSettings.DEFAULT, pack.shadow());
        assertEquals(1, pack.warnings().size(), pack.warnings().toString());
        assertTrue(pack.warnings().get(0).contains("shadowMapResolution"), pack.warnings().get(0));
    }

    @Test
    void aShadowConstantBehindAConditionalFollowsTheLiveBranch(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", FINAL);
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh", """
            #define QUALITY 2
            #if QUALITY > 1
            const int shadowMapResolution = 4096;
            #else
            const int shadowMapResolution = 512;
            #endif
            void main() { gl_FragData[0] = vec4(1.0); }
            """);
        CompiledPack pack = compile(tmp);
        assertEquals(4096, pack.shadow().resolution());
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void theShadowProgramMayReadTheNoiseTextureAndWarnsAboutWhatItCannotRead(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", FINAL);
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh", """
            uniform sampler2D noisetex;
            uniform sampler2D depthtex0;
            void main() { gl_FragData[0] = texture2D(noisetex, vec2(0.5)) + texture2D(depthtex0, vec2(0.5)); }
            """);
        CompiledPack pack = compile(tmp);
        assertNotNull(pack.shadowProgram());
        assertEquals(1, pack.warnings().size(), pack.warnings().toString());
        assertTrue(pack.warnings().get(0).contains("shadow samples depthtex0") && pack.warnings().get(0).contains("black"));
    }
}
