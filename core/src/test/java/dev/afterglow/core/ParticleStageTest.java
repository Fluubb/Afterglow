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

class ParticleStageTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-particles-test");
    static final String FINAL =
        "uniform sampler2D colortex0;\nvarying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord); }\n";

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
        Files.writeString(root.resolve("shaders/" + name + ".vsh"), SkyHandStageTest.VERTEX);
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
        assertEquals(Optional.of("gbuffers_particles"), ProgramSelector.select(DrawKind.PARTICLE, all));
        assertEquals(Optional.of("gbuffers_particles_translucent"), ProgramSelector.select(DrawKind.TRANSLUCENT_PARTICLE, all));
        assertEquals(Optional.of("gbuffers_weather"), ProgramSelector.select(DrawKind.WEATHER, all));
        assertEquals(Optional.of("gbuffers_entities_translucent"), ProgramSelector.select(DrawKind.TRANSLUCENT_ENTITY, all));
        // A program for the opaque form stands in for the translucent one before any shared program does.
        Set<String> opaqueForms = Set.of("gbuffers_particles", "gbuffers_entities", "gbuffers_textured_lit");
        assertEquals(Optional.of("gbuffers_particles"), ProgramSelector.select(DrawKind.TRANSLUCENT_PARTICLE, opaqueForms));
        assertEquals(Optional.of("gbuffers_entities"), ProgramSelector.select(DrawKind.TRANSLUCENT_ENTITY, opaqueForms));
        assertEquals(Optional.of("gbuffers_textured_lit"), ProgramSelector.select(DrawKind.WEATHER, opaqueForms));
        Set<String> shared = Set.of("gbuffers_textured", "gbuffers_basic", "gbuffers_terrain");
        for (DrawKind kind : List.of(DrawKind.PARTICLE, DrawKind.TRANSLUCENT_PARTICLE, DrawKind.WEATHER, DrawKind.TRANSLUCENT_ENTITY)) {
            assertEquals(Optional.of("gbuffers_textured"), ProgramSelector.select(kind, shared), kind.name());
            assertEquals(Optional.empty(), ProgramSelector.select(kind, Set.of("gbuffers_terrain", "gbuffers_water")), kind.name());
        }
    }

    @Test
    void kindsAndStages() {
        assertEquals(PassStage.OPAQUE, DrawKind.PARTICLE.stage());
        assertEquals(PassStage.TRANSLUCENT, DrawKind.TRANSLUCENT_PARTICLE.stage());
        assertEquals(PassStage.TRANSLUCENT, DrawKind.WEATHER.stage());
        assertEquals(PassStage.TRANSLUCENT, DrawKind.TRANSLUCENT_ENTITY.stage());
        assertTrue(DrawKind.PARTICLE.particleFormat() && DrawKind.TRANSLUCENT_PARTICLE.particleFormat()
            && DrawKind.WEATHER.particleFormat());
        assertFalse(DrawKind.TRANSLUCENT_ENTITY.particleFormat() || DrawKind.HAND.particleFormat());
        assertFalse(DrawKind.TRANSLUCENT_ENTITY.isTerrain() || DrawKind.WEATHER.isTerrain() || DrawKind.WEATHER.isSky());
        // The three kinds a pack could always have a program for keep the strict rule.
        assertFalse(DrawKind.TERRAIN.standInMayFail() || DrawKind.ENTITY.standInMayFail()
            || DrawKind.TRANSLUCENT_TERRAIN.standInMayFail());
        assertTrue(DrawKind.WEATHER.standInMayFail() && DrawKind.HAND.standInMayFail() && DrawKind.SKY_BASIC.standInMayFail());
    }

    @Test
    void theTestPackCompilesInTheTwoStagesOfTheMainPass() throws Exception {
        CompiledPack pack = compile(PACK);
        assertNull(pack.gbufferError());
        // Opaque particles are drawn in the opaque stage, translucent ones after it, each by its own program.
        assertArrayEquals(new int[] {0, 5, 6, 7}, pack.translucentTargets());
        assertArrayEquals(new int[] {0, 4}, pack.gbufferTargets());
        assertArrayEquals(new int[0], pack.skyTargets());
        assertArrayEquals(new int[0], pack.handTargets());
        assertEquals(List.of(DrawKind.PARTICLE, DrawKind.TRANSLUCENT_PARTICLE, DrawKind.WEATHER, DrawKind.TRANSLUCENT_ENTITY),
            pack.gbufferPrograms().stream().map(GbufferProgram::kind).toList());
        assertEquals("gbuffers_particles", of(pack, DrawKind.PARTICLE).orElseThrow().programName());
        assertEquals("gbuffers_particles_translucent", of(pack, DrawKind.TRANSLUCENT_PARTICLE).orElseThrow().programName());
        assertArrayEquals(new int[] {0, 5}, of(pack, DrawKind.WEATHER).orElseThrow().drawBuffers());
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void theParticleLayoutReadsTextureColourAndLightmap() throws Exception {
        CompiledPack pack = compile(PACK);
        for (DrawKind kind : List.of(DrawKind.PARTICLE, DrawKind.TRANSLUCENT_PARTICLE, DrawKind.WEATHER)) {
            String vertex = of(pack, kind).orElseThrow().vertexSource();
            assertTrue(vertex.contains("layout(location = 1) in vec2 UV0;"), kind.name());
            assertTrue(vertex.contains("layout(location = 2) in vec4 Color;"), kind.name());
            assertTrue(vertex.contains("layout(location = 3) in ivec2 UV2;"), kind.name());
            assertTrue(vertex.contains("#define afterglow_Color (Color * ColorModulator)"), kind.name());
            assertFalse(vertex.contains("in vec3 Normal;") || vertex.contains("in ivec2 UV1;"), kind.name());
            assertTrue(of(pack, kind).orElseThrow().samplers().containsAll(List.of("Sampler0", "Sampler2")), kind.name());
        }
        String entity = of(pack, DrawKind.TRANSLUCENT_ENTITY).orElseThrow().vertexSource();
        assertTrue(entity.contains("layout(location = 5) in vec3 Normal;"));
    }

    @Test
    void particlesAndWeatherDropNearlyClearTexelsUnlessThePackSaysOtherwise(@TempDir Path tmp) throws Exception {
        CompiledPack pack = compile(PACK);
        for (DrawKind kind : List.of(DrawKind.PARTICLE, DrawKind.TRANSLUCENT_PARTICLE, DrawKind.WEATHER)) {
            assertTrue(of(pack, kind).orElseThrow().fragmentSource().contains("#define AFTERGLOW_ALPHA_TEST 0.1\n"), kind.name());
        }
        assertFalse(of(pack, DrawKind.TRANSLUCENT_ENTITY).orElseThrow().fragmentSource().contains("AFTERGLOW_ALPHA_TEST 0.1"));

        program(tmp, "gbuffers_particles", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("0"));
        Files.writeString(tmp.resolve("shaders/shaders.properties"), "alphaTest.gbuffers_particles=off\nblend.gbuffers_weather=off\n");
        CompiledPack own = compile(tmp);
        String particles = of(own, DrawKind.PARTICLE).orElseThrow().fragmentSource();
        assertTrue(particles.contains("#define AFTERGLOW_NO_ALPHA_TEST") && !particles.contains("AFTERGLOW_ALPHA_TEST 0.1"));
        assertTrue(of(own, DrawKind.WEATHER).orElseThrow().blends().get(0).off());
        assertSame(PackCompiler.KEEP_BLEND, of(own, DrawKind.PARTICLE).orElseThrow().blends().get(0));
    }

    @Test
    void aTranslucentStageProgramMayReadCapturedDepthAndACopyOfWhatItWrites(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("0", "depthtex1", "colortex4"));
        assertNull(compile(tmp).gbufferError());
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("04", "colortex4"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {4}, of(pack, DrawKind.WEATHER).orElseThrow().readsWhileWritten());
        assertArrayEquals(new int[] {4}, pack.readsWhileWritten(dev.afterglow.core.PassStage.TRANSLUCENT));
    }

    @Test
    void aSharedProgramThatCannotDrawTheNewKindsLeavesThemToTheGame(@TempDir Path tmp) throws Exception {
        // Before these kinds existed this pack loaded: gbuffers_textured was used for nothing.
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_water", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_skybasic", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_skytextured", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_hand", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_entities", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_entities_translucent", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_textured", "/* DRAWBUFFERS:03 */\nvoid main() { gl_FragData[0] = notDeclared; gl_FragData[1] = vec4(0.0); }\n");
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertTrue(of(pack, DrawKind.PARTICLE).isEmpty() && of(pack, DrawKind.TRANSLUCENT_PARTICLE).isEmpty()
            && of(pack, DrawKind.WEATHER).isEmpty());
        assertTrue(of(pack, DrawKind.TRANSLUCENT_ENTITY).isPresent());
        assertArrayEquals(new int[] {0}, pack.translucentTargets(), "a kind left to the game adds no attachment");
        for (String what : List.of("particles", "translucent particles", "rain and snow")) {
            assertTrue(pack.warnings().stream().anyMatch(w -> w.startsWith("gbuffers_textured is not used for " + what + ": ")),
                what + " in " + pack.warnings());
        }
    }

    @Test
    void theEntityProgramStandsInForTranslucentEntitiesAndMayFailThere(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_entities", GbufferSamplersTest.fragment("02"));
        CompiledPack pack = compile(tmp);
        assertEquals("gbuffers_entities", of(pack, DrawKind.TRANSLUCENT_ENTITY).orElseThrow().programName());
        assertArrayEquals(new int[] {0, 2}, pack.translucentTargets());

        // With a water program that writes buffer 2, an entity program that reads it reads a copy for translucent
        // entities, and the buffer itself in the opaque stage, where nothing writes it.
        program(tmp, "gbuffers_water", GbufferSamplersTest.fragment("02"));
        program(tmp, "gbuffers_entities", GbufferSamplersTest.fragment("0", "colortex2"));
        CompiledPack split = compile(tmp);
        assertNull(split.gbufferError());
        assertArrayEquals(new int[0], of(split, DrawKind.ENTITY).orElseThrow().readsWhileWritten());
        assertArrayEquals(new int[] {2}, of(split, DrawKind.TRANSLUCENT_ENTITY).orElseThrow().readsWhileWritten());
    }

    @Test
    void aProgramWrittenForOneNewKindThatCannotBeUsedLeavesOnlyThatKindToTheGame(@TempDir Path tmp) throws Exception {
        // Before these kinds existed their programs were not loaded at all: a broken one must not cost the pack the rest.
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("02"));
        program(tmp, "gbuffers_water", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("0", "depthtex0"));
        program(tmp, "gbuffers_particles", "/* DRAWBUFFERS:0 */\nvoid main() { gl_FragData[0] = notDeclared; }\n");
        program(tmp, "gbuffers_entities_translucent", "/* RENDERTARGETS: 0,99 */\nvoid main() { gl_FragData[0] = vec4(1.0); }\n");
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        // The weather program reads depthtex0, which in its stage is the depth before translucents: it is used.
        assertEquals(List.of(DrawKind.TERRAIN, DrawKind.TRANSLUCENT_TERRAIN, DrawKind.WEATHER),
            pack.gbufferPrograms().stream().map(GbufferProgram::kind).toList());
        assertArrayEquals(new int[] {0, 2}, pack.gbufferTargets());
        assertArrayEquals(new int[] {0}, pack.translucentTargets());
        for (String start : List.of("gbuffers_particles is not used for particles: ",
                "gbuffers_particles is not used for translucent particles: ",
                "gbuffers_entities_translucent is not used for translucent entities: ")) {
            assertTrue(pack.warnings().stream().anyMatch(w -> w.startsWith(start)), start + " in " + pack.warnings());
        }
    }

    @Test
    void aHandProgramOfItsOwnStillFollowsTheGbufferRule(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_hand", "/* DRAWBUFFERS:0 */\nvoid main() { gl_FragData[0] = notDeclared; }\n");
        Files.writeString(tmp.resolve("shaders/final.fsh"), FINAL);
        assertNotNull(compile(tmp).gbufferError());
        assertFalse(DrawKind.HAND.anyProgramMayFail() || DrawKind.SKY_BASIC.anyProgramMayFail() || DrawKind.ENTITY.anyProgramMayFail());
        assertTrue(DrawKind.PARTICLE.anyProgramMayFail() && DrawKind.TRANSLUCENT_PARTICLE.anyProgramMayFail()
            && DrawKind.WEATHER.anyProgramMayFail() && DrawKind.TRANSLUCENT_ENTITY.anyProgramMayFail());
    }

    @Test
    void aProgramMayWriteAndReadTheHigherBuffers(@TempDir Path tmp) throws Exception {
        // Complementary's rain writes only buffer 12, and a composite program reads it.
        program(tmp, "gbuffers_weather", "/* RENDERTARGETS: 12 */\nvoid main() { gl_FragData[0] = vec4(1.0); }\n");
        program(tmp, "gbuffers_entities_translucent", "/* RENDERTARGETS: 0,3,13 */\nuniform sampler2D colortex12;\n"
            + "void main() { gl_FragData[0] = texture2D(colortex12, vec2(0.5)); gl_FragData[1] = vec4(0.0); gl_FragData[2] = vec4(1.0); }\n");
        Files.writeString(tmp.resolve("shaders/final.fsh"), "uniform sampler2D colortex0;\nuniform sampler2D colortex13;\n"
            + "varying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord) + texture2D(colortex13, texcoord); }\n");
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        // The entity program reads buffer 12, which the stage writes: it reads a copy taken as the stage began.
        assertArrayEquals(new int[] {12}, of(pack, DrawKind.TRANSLUCENT_ENTITY).orElseThrow().readsWhileWritten());
        assertArrayEquals(new int[] {0, 3, 12, 13}, pack.translucentTargets());
        GbufferProgram weather = of(pack, DrawKind.WEATHER).orElseThrow();
        assertArrayEquals(new int[] {12}, weather.drawBuffers());
        // Its one output goes to the stage's attachment for buffer 12, the third.
        assertTrue(weather.fragmentSource().contains("layout(location = 2) out vec4 afterglow_out0;"), weather.fragmentSource());
        assertTrue(pack.programs().get(0).samplers().contains("colortex13"));
    }

    @Test
    void aNewKindThatWritesWhatAnOlderProgramReadsIsLeftToTheGame(@TempDir Path a, @TempDir Path b) throws Exception {
        // Both packs loaded before the new kinds existed. The entity program now also draws translucent entities,
        // which would put buffer 2 among the translucent stage's attachments, where the water program reads it.
        program(a, "gbuffers_terrain", GbufferSamplersTest.fragment("0"));
        program(a, "gbuffers_water", GbufferSamplersTest.fragment("0", "colortex2"));
        program(a, "gbuffers_entities", GbufferSamplersTest.fragment("02"));
        CompiledPack pack = compile(a);
        assertNull(pack.gbufferError());
        assertEquals(List.of(DrawKind.TERRAIN, DrawKind.ENTITY, DrawKind.TRANSLUCENT_TERRAIN),
            pack.gbufferPrograms().stream().map(GbufferProgram::kind).toList());
        assertArrayEquals(new int[] {0}, pack.translucentTargets());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.equals("gbuffers_entities is not used for translucent entities: "
            + "it writes colour buffer 2, which gbuffers_water reads")), pack.warnings().toString());

        // The same through opaque particles: the shared program writes what the terrain program reads.
        program(b, "gbuffers_terrain", GbufferSamplersTest.fragment("0", "colortex3"));
        program(b, "gbuffers_entities", GbufferSamplersTest.fragment("0"));
        program(b, "gbuffers_textured", GbufferSamplersTest.fragment("03"));
        CompiledPack shared = compile(b);
        assertNull(shared.gbufferError());
        assertTrue(shared.gbufferPrograms().stream().anyMatch(g -> g.kind() == DrawKind.TERRAIN));
        assertTrue(of(shared, DrawKind.PARTICLE).isEmpty());
        assertArrayEquals(new int[] {0}, shared.gbufferTargets());
        assertTrue(shared.warnings().stream().anyMatch(w -> w.startsWith("gbuffers_textured is not used for particles: it writes colour buffer 3")),
            shared.warnings().toString());
    }

    @Test
    void twoStrictProgramsThatShareABufferBothRun(@TempDir Path tmp) throws Exception {
        // Terrain reads a copy of buffer 3, which the entity program writes.
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("0", "colortex3"));
        program(tmp, "gbuffers_entities", GbufferSamplersTest.fragment("03"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), FINAL);
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {3}, of(pack, DrawKind.TERRAIN).orElseThrow().readsWhileWritten());
    }

    @Test
    void theAttachmentLimitDropsOnlyAKindThatHelps(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_water", GbufferSamplersTest.fragment("01234567"));
        program(tmp, "gbuffers_weather", "/* RENDERTARGETS: 12 */\nvoid main() { gl_FragData[0] = vec4(1.0); }\n");
        program(tmp, "gbuffers_entities_translucent", GbufferSamplersTest.fragment("0"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        // Translucent entities add no buffer of their own: dropping them would not help, and they stay.
        assertTrue(of(pack, DrawKind.TRANSLUCENT_ENTITY).isPresent() && of(pack, DrawKind.WEATHER).isEmpty());
        assertEquals(8, pack.translucentTargets().length);
        assertTrue(pack.warnings().stream().noneMatch(w -> w.startsWith("gbuffers_entities_translucent is not used")),
            pack.warnings().toString());
    }

    @Test
    void aStageHasAtMostEightAttachments(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_water", GbufferSamplersTest.fragment("01234567"));
        program(tmp, "gbuffers_weather", "/* RENDERTARGETS: 0,12 */\nvoid main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(1.0); }\n");
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertTrue(of(pack, DrawKind.TRANSLUCENT_TERRAIN).isPresent() && of(pack, DrawKind.WEATHER).isEmpty());
        assertEquals(8, pack.translucentTargets().length);
        assertTrue(pack.warnings().stream().anyMatch(w -> w.startsWith("gbuffers_weather is not used for rain and snow: ")
            && w.contains("9 colour buffers")), pack.warnings().toString());

        // A stage whose strict programs alone need more than eight is the pack's gbuffer error.
        program(tmp, "gbuffers_water", "/* RENDERTARGETS: 0,1,2,3,4,5,6,7,8 */\nvoid main() { gl_FragData[0] = vec4(1.0); }\n");
        Files.writeString(tmp.resolve("shaders/final.fsh"), FINAL);
        CompiledPack over = compile(tmp);
        assertNotNull(over.gbufferError());
        assertTrue(over.gbufferError().contains("9 colour buffers"), over.gbufferError());
    }

    @Test
    void theBudgetCountsTheNewPrograms(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("0", "colortex1", "colortex2", "colortex3", "colortex4"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), FINAL);
        Optional<String> over = SamplerBudget.firstOver(compile(tmp), 6);
        assertTrue(over.isPresent() && over.get().startsWith("gbuffers_weather samples 7 textures"), over.toString());
    }
}
