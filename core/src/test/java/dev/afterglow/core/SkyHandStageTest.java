package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkyHandStageTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-sky-hand-test");
    static final String VERTEX = "void main() { gl_Position = ftransform(); }\n";

    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static void program(Path root, String name, String fragment) throws Exception {
        Files.createDirectories(root.resolve("shaders"));
        Files.writeString(root.resolve("shaders/" + name + ".vsh"), VERTEX);
        Files.writeString(root.resolve("shaders/" + name + ".fsh"), fragment);
    }

    static CompiledPack compile(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    static Optional<GbufferProgram> of(CompiledPack pack, DrawKind kind) {
        return pack.gbufferPrograms().stream().filter(p -> p.kind() == kind).findFirst();
    }

    @Test
    void selection() {
        Set<String> all = Set.copyOf(ProgramSelector.GBUFFER_NAMES);
        assertEquals(Optional.of("gbuffers_skybasic"), ProgramSelector.select(DrawKind.SKY_BASIC, all));
        assertEquals(Optional.of("gbuffers_skybasic"), ProgramSelector.select(DrawKind.SKY_SUNRISE, all));
        assertEquals(Optional.of("gbuffers_skytextured"), ProgramSelector.select(DrawKind.SKY_TEXTURED, all));
        assertEquals(Optional.of("gbuffers_hand"), ProgramSelector.select(DrawKind.HAND, all));
        Set<String> shared = Set.of("gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic", "gbuffers_terrain");
        assertEquals(Optional.of("gbuffers_basic"), ProgramSelector.select(DrawKind.SKY_BASIC, shared));
        assertEquals(Optional.of("gbuffers_textured"), ProgramSelector.select(DrawKind.SKY_TEXTURED, shared));
        assertEquals(Optional.of("gbuffers_textured_lit"), ProgramSelector.select(DrawKind.HAND, shared));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.SKY_BASIC, Set.of("gbuffers_textured", "gbuffers_terrain")));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.HAND, Set.of("gbuffers_terrain", "gbuffers_entities")));
    }

    @Test
    void kindsAndStages() {
        assertEquals(PassStage.SKY, DrawKind.SKY_SUNRISE.stage());
        assertEquals(PassStage.HAND, DrawKind.HAND.stage());
        assertEquals(PassStage.OPAQUE, DrawKind.ENTITY.stage());
        assertEquals(PassStage.TRANSLUCENT, DrawKind.TRANSLUCENT_TERRAIN.stage());
        assertTrue(DrawKind.SKY_TEXTURED.isSky() && !DrawKind.HAND.isSky());
        assertFalse(DrawKind.HAND.isTerrain() || DrawKind.SKY_BASIC.isTerrain() || DrawKind.HAND.translucent());
        assertTrue(PassStage.HAND.afterOpaque() && PassStage.TRANSLUCENT.afterOpaque());
        assertFalse(PassStage.SKY.afterOpaque() || PassStage.OPAQUE.afterOpaque());
        assertEquals(SamplerNames.DEPTH_NO_TRANSLUCENTS, SamplerNames.resolve("depthtex1"));
        assertEquals(SamplerNames.DEPTH_NO_HAND, SamplerNames.resolve("depthtex2"));
        assertFalse(SamplerNames.isShadow(SamplerNames.DEPTH_NO_HAND));
    }

    @Test
    void theTestPackCompilesInItsStagesWithNoOpaqueProgram() throws Exception {
        CompiledPack pack = compile(PACK);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {0}, pack.skyTargets());
        assertArrayEquals(new int[] {0, 5}, pack.handTargets());
        assertArrayEquals(new int[0], pack.gbufferTargets());
        assertArrayEquals(new int[0], pack.translucentTargets());
        assertArrayEquals(pack.handTargets(), pack.targets(PassStage.HAND));
        assertArrayEquals(pack.gbufferTargets(), pack.targets(PassStage.OPAQUE));
        assertTrue(pack.settings().cloudsOff());
        assertEquals(List.of(DrawKind.SKY_BASIC, DrawKind.SKY_SUNRISE, DrawKind.SKY_TEXTURED, DrawKind.HAND),
            pack.gbufferPrograms().stream().map(GbufferProgram::kind).toList());
        GbufferProgram hand = of(pack, DrawKind.HAND).orElseThrow();
        assertEquals("gbuffers_hand", hand.programName());
        assertArrayEquals(new int[] {0, 5}, hand.drawBuffers());
    }

    @Test
    void skyLayoutsReadTheColourModulator() throws Exception {
        CompiledPack pack = compile(PACK);
        String basic = of(pack, DrawKind.SKY_BASIC).orElseThrow().vertexSource();
        String sunrise = of(pack, DrawKind.SKY_SUNRISE).orElseThrow().vertexSource();
        String textured = of(pack, DrawKind.SKY_TEXTURED).orElseThrow().vertexSource();
        assertTrue(basic.contains("#define afterglow_Color ColorModulator"));
        assertFalse(basic.contains("in vec4 Color;") || basic.contains("in vec2 UV0;"));
        assertTrue(sunrise.contains("in vec4 Color;") && sunrise.contains("#define afterglow_Color (Color * ColorModulator)"));
        assertTrue(textured.contains("layout(location = 1) in vec2 UV0;") && !textured.contains("in vec4 Color;"));
        assertEquals("gbuffers_skybasic", of(pack, DrawKind.SKY_SUNRISE).orElseThrow().programName());
    }

    @Test
    void aHandProgramMayReadCapturedDepthAndWhatEarlierStagesWrote(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("04"));
        program(tmp, "gbuffers_hand", GbufferSamplersTest.fragment("0", "depthtex1", "depthtex2", "colortex4"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {0, 4}, pack.gbufferTargets());
        assertArrayEquals(new int[] {0}, pack.handTargets());
    }

    @Test
    void aHandProgramReadsACopyOfWhatItWrites(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_hand", GbufferSamplersTest.fragment("05", "colortex5"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {5}, pack.readsWhileWritten(PassStage.HAND));
        assertArrayEquals(new int[0], pack.readsWhileWritten(PassStage.OPAQUE));
    }

    @Test
    void aSkyProgramReadsDepthAsTheFarPlane(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_skybasic", GbufferSamplersTest.fragment("0", "depthtex1"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.contains("reads depthtex1 as the far plane")), pack.warnings().toString());
    }

    @Test
    void aSharedProgramThatNeedsTheLightmapIsNotUsedForTheSky(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/gbuffers_textured.vsh"), """
            varying vec2 uv;
            void main() { gl_Position = ftransform(); uv = gl_MultiTexCoord0.xy; }
            """);
        Files.writeString(tmp.resolve("shaders/gbuffers_textured.fsh"), """
            uniform sampler2D texture;
            uniform sampler2D lightmap;
            varying vec2 uv;
            /* DRAWBUFFERS:0 */
            void main() { gl_FragData[0] = texture2D(texture, uv) * texture2D(lightmap, uv); }
            """);
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertTrue(of(pack, DrawKind.SKY_TEXTURED).isEmpty());
        assertTrue(of(pack, DrawKind.HAND).isPresent());
        assertTrue(of(pack, DrawKind.TERRAIN).isPresent());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.contains("gbuffers_textured is not used for the sun and moon")),
            pack.warnings().toString());
        assertArrayEquals(new int[0], pack.skyTargets(), "a stage with no usable program has no attachments");
    }

    @Test
    void aSharedProgramThatCannotDrawTheSkyOrHandLeavesThemToTheGame(@TempDir Path tmp) throws Exception {
        // Before the sky and hand kinds existed this pack loaded: gbuffers_textured was not selected for anything.
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_entities", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_water", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_textured", "/* DRAWBUFFERS:03 */\nvoid main() { gl_FragData[0] = notDeclared; gl_FragData[1] = vec4(0.0); }\n");
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        // The entity program also draws translucent entities; the textured one cannot draw particles or weather either.
        assertEquals(List.of(DrawKind.TERRAIN, DrawKind.ENTITY, DrawKind.TRANSLUCENT_TERRAIN, DrawKind.TRANSLUCENT_ENTITY),
            pack.gbufferPrograms().stream().map(GbufferProgram::kind).toList());
        assertArrayEquals(new int[0], pack.skyTargets());
        assertArrayEquals(new int[0], pack.handTargets());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.startsWith("gbuffers_textured is not used for the hand: ")
            && w.contains("notDeclared")), pack.warnings().toString());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.startsWith("gbuffers_textured is not used for the sun and moon: ")),
            pack.warnings().toString());
    }

    @Test
    void aHandProgramOfItsOwnThatDoesNotCompileStillFollowsTheGbufferRule(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_hand", "/* DRAWBUFFERS:0 */\nvoid main() { gl_FragData[0] = notDeclared; }\n");
        Files.writeString(tmp.resolve("shaders/final.fsh"),
            "uniform sampler2D colortex0;\nvarying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord); }\n");
        CompiledPack pack = compile(tmp);
        assertNotNull(pack.gbufferError());
        assertTrue(pack.gbufferPrograms().isEmpty());
    }

    @Test
    void theBudgetCountsTheNewPrograms(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_hand", GbufferSamplersTest.fragment("0", "colortex1", "colortex2", "colortex3", "colortex4"));
        Files.writeString(tmp.resolve("shaders/final.fsh"),
            "uniform sampler2D colortex0;\nvarying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord); }\n");
        Optional<String> over = SamplerBudget.firstOver(compile(tmp), 6);
        assertTrue(over.isPresent() && over.get().startsWith("gbuffers_hand samples 7 textures"), over.toString());
    }
}
