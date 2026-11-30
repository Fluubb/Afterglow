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

class TranslucentStageTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-water-test");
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

    static void write(Path root, String path, String text) throws Exception {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static void program(Path root, String name, String fragment) throws Exception {
        write(root, "shaders/" + name + ".vsh", VERTEX);
        write(root, "shaders/" + name + ".fsh", fragment);
    }

    /** A fragment stage that writes the given buffers and reads each sampler once. */
    static String fragment(String drawBuffers, String... samplers) {
        return GbufferSamplersTest.fragment(drawBuffers, samplers);
    }

    static CompiledPack compile(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    static GbufferProgram of(CompiledPack pack, DrawKind kind) {
        return pack.gbufferPrograms().stream().filter(p -> p.kind() == kind).findFirst().orElseThrow();
    }

    @Test
    void selection() {
        assertEquals(Optional.of("gbuffers_water"),
            ProgramSelector.select(DrawKind.TRANSLUCENT_TERRAIN, Set.of("gbuffers_water", "gbuffers_terrain", "gbuffers_basic")));
        assertEquals(Optional.of("gbuffers_textured"),
            ProgramSelector.select(DrawKind.TRANSLUCENT_TERRAIN, Set.of("gbuffers_terrain", "gbuffers_textured", "gbuffers_basic")));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.TRANSLUCENT_TERRAIN, Set.of("gbuffers_terrain", "gbuffers_entities")));
        assertEquals(Optional.of("gbuffers_terrain"), ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_water", "gbuffers_terrain")));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_water")));
        assertTrue(DrawKind.TRANSLUCENT_TERRAIN.isTerrain() && DrawKind.TRANSLUCENT_TERRAIN.translucent());
        assertTrue(DrawKind.TERRAIN.isTerrain() && !DrawKind.TERRAIN.translucent());
        assertFalse(DrawKind.ENTITY.isTerrain());
    }

    @Test
    void theTestPackCompilesInTwoStages() throws Exception {
        CompiledPack pack = compile(PACK);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {0, 4}, pack.gbufferTargets());
        assertArrayEquals(new int[] {0, 5}, pack.translucentTargets());
        GbufferProgram water = of(pack, DrawKind.TRANSLUCENT_TERRAIN);
        assertEquals("gbuffers_water", water.programName());
        // colortex4 is written by the opaque stage and read by this one; depthtex1 is the depth captured between them.
        assertTrue(water.samplers().containsAll(List.of("depthtex1", "colortex4")), water.samplers().toString());
        assertEquals(List.of(new GeometryStates.Blend(false, "ONE", "ZERO", "ONE", "ZERO"), GeometryStates.Blend.OFF), water.blends());
        assertTrue(water.fragmentSource().contains("#define AFTERGLOW_ALPHA_TEST 0.5"), water.fragmentSource());
        GbufferProgram terrain = of(pack, DrawKind.TERRAIN);
        assertSame(PackCompiler.KEEP_BLEND, terrain.blends().get(0));
        assertFalse(terrain.fragmentSource().contains("#define AFTERGLOW_ALPHA_TEST"));
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void aPackWithoutATranslucentProgramCompilesAsBefore(@TempDir Path tmp) throws Exception {
        // Terrain only: an entity program would also draw translucent entities, in the translucent stage.
        program(tmp, "gbuffers_terrain", fragment("02"));
        CompiledPack pack = compile(tmp);
        assertEquals(1, pack.gbufferPrograms().size());
        assertArrayEquals(new int[] {0, 2}, pack.gbufferTargets());
        assertEquals(0, pack.translucentTargets().length);
    }

    @Test
    void eachStageChecksItsOwnTargets(@TempDir Path a, @TempDir Path b, @TempDir Path c) throws Exception {
        // Reads what only the opaque stage writes: fine.
        program(a, "gbuffers_terrain", fragment("06"));
        program(a, "gbuffers_water", fragment("03", "colortex6"));
        CompiledPack pack = compile(a);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {0, 6}, pack.gbufferTargets());
        assertArrayEquals(new int[] {0, 3}, pack.translucentTargets());
        assertArrayEquals(new int[0], pack.readsWhileWritten(PassStage.TRANSLUCENT));
        // Reads what it writes itself: a copy, by buffer and not by name.
        program(b, "gbuffers_terrain", fragment("0"));
        program(b, "gbuffers_water", fragment("03", "composite"));
        CompiledPack own = compile(b);
        assertArrayEquals(new int[] {3}, own.readsWhileWritten(PassStage.TRANSLUCENT));
        assertArrayEquals(new int[0], own.readsWhileWritten(PassStage.OPAQUE));
        // The opaque stage reads a copy of what the opaque stage writes, whatever the translucent stage does.
        program(c, "gbuffers_terrain", fragment("06", "colortex6"));
        program(c, "gbuffers_water", fragment("0"));
        assertArrayEquals(new int[] {6}, compile(c).readsWhileWritten(PassStage.OPAQUE));
    }

    @Test
    void depthBeforeTranslucentsIsForTheTranslucentStageOnly(@TempDir Path a, @TempDir Path b, @TempDir Path c) throws Exception {
        program(a, "gbuffers_water", fragment("0", "depthtex1", "depthtex2"));
        assertNull(compile(a).gbufferError());
        // depthtex0 there is the same capture: the depth being drawn cannot be read (BSL's rain reads it).
        program(b, "gbuffers_water", fragment("0", "depthtex0"));
        CompiledPack current = compile(b);
        assertNull(current.gbufferError());
        assertTrue(current.warnings().stream().anyMatch(w -> w.contains("gbuffers_water reads depthtex0 as the depth before translucents")),
            current.warnings().toString());
        // In the opaque stage it is the far plane.
        program(c, "gbuffers_terrain", fragment("0", "depthtex1"));
        assertTrue(compile(c).warnings().stream().anyMatch(w -> w.contains("as the far plane")));
    }

    @Test
    void aSharedProgramServesBothStagesWithItsOwnSlotsInEach(@TempDir Path tmp) throws Exception {
        // Opaque stage: terrain writes 0 and 2, the shared program 0 and 5, so 5 is attachment 2 there.
        // Translucent stage: only the shared program draws, so 5 is attachment 1.
        program(tmp, "gbuffers_terrain", fragment("02"));
        program(tmp, "gbuffers_basic", fragment("05"));
        CompiledPack pack = compile(tmp);
        assertArrayEquals(new int[] {0, 2, 5}, pack.gbufferTargets());
        assertArrayEquals(new int[] {0, 5}, pack.translucentTargets());
        GbufferProgram entities = of(pack, DrawKind.ENTITY);
        GbufferProgram translucent = of(pack, DrawKind.TRANSLUCENT_TERRAIN);
        assertEquals("gbuffers_basic", entities.programName());
        assertEquals("gbuffers_basic", translucent.programName());
        assertTrue(entities.fragmentSource().contains("layout(location = 2) out vec4 afterglow_out1;"), entities.fragmentSource());
        assertTrue(translucent.fragmentSource().contains("layout(location = 1) out vec4 afterglow_out1;"), translucent.fragmentSource());
    }

    @Test
    void blendSettingsFollowTheProgramsDrawBuffers(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_water", fragment("034"));
        write(tmp, "shaders/shaders.properties", """
            blend.gbuffers_water=SRC_ALPHA ONE_MINUS_SRC_ALPHA ONE ONE_MINUS_SRC_ALPHA
            blend.gbuffers_water.colortex4=off
            blend.gbuffers_water.colortex6=off
            alphaTest.gbuffers_water=off
            """);
        CompiledPack pack = compile(tmp);
        GbufferProgram water = of(pack, DrawKind.TRANSLUCENT_TERRAIN);
        GeometryStates.Blend alpha = new GeometryStates.Blend(false, "SRC_ALPHA", "ONE_MINUS_SRC_ALPHA", "ONE", "ONE_MINUS_SRC_ALPHA");
        assertEquals(List.of(alpha, alpha, GeometryStates.Blend.OFF), water.blends());
        assertTrue(water.fragmentSource().contains("#define AFTERGLOW_NO_ALPHA_TEST"), water.fragmentSource());
        // The line for a buffer the program does not write is reported, once.
        assertEquals(1, pack.warnings().stream().filter(w -> w.contains("colortex6") || w.contains("colour buffer 6")).count(),
            pack.warnings().toString());
    }

    @Test
    void theAlphaTestDefinesCompileInEveryForm(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_water", fragment("0"));
        GbufferProgram plain = of(compile(tmp), DrawKind.TRANSLUCENT_TERRAIN);
        for (String defines : List.of("", "#define ALPHA_CUTOUT 0.5\n", "#define AFTERGLOW_ALPHA_TEST 0.25\n",
                "#define AFTERGLOW_ALPHA_TEST 0.25\n#define ALPHA_CUTOUT 0.5\n", "#define AFTERGLOW_NO_ALPHA_TEST\n#define ALPHA_CUTOUT 0.5\n")) {
            String source = IncludeExpander.expand(PackCompiler.withDefines(plain.fragmentSource(), defines), VanillaStandIns.INCLUDES);
            assertEquals(Optional.empty(), validator.validate(source, GlslRewriter.Stage.FRAGMENT, "water"), defines);
        }
        // The pack's test replaces the game's cutout; "off" removes both.
        String epilogue = plain.fragmentSource().substring(plain.fragmentSource().lastIndexOf("void main()"));
        assertTrue(epilogue.contains("#ifndef AFTERGLOW_NO_ALPHA_TEST") && epilogue.contains("#ifdef AFTERGLOW_ALPHA_TEST"), epilogue);
    }

    @Test
    void theTextureBudgetCountsTheTranslucentProgram(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_water", fragment("0", "noisetex", "depthtex1", "colortex1", "colortex2", "colortex3"));
        CompiledPack pack = compile(tmp);
        assertTrue(SamplerBudget.firstOver(pack, 7).orElseThrow().contains("gbuffers_water"));
        assertEquals(Optional.empty(), SamplerBudget.firstOver(pack, 8));
    }
}
