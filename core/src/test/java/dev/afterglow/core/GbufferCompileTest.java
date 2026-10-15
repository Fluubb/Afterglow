package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GbufferCompileTest {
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
        Path root = Path.of(System.getProperty("afterglow.testpacks")).resolve(packName);
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load(packName, files), validator, VanillaStandIns.INCLUDES);
        }
    }

    @Test
    void includeExpanderInlinesEachFileOnce() {
        String out = IncludeExpander.expand("a\n#include <minecraft:x.glsl>\n#include <minecraft:x.glsl>\nb\n",
            Map.of("x.glsl", "X\n#include <minecraft:y.glsl>\n", "y.glsl", "Y\n"));
        assertEquals("a\nX\nY\n\nb\n", out);
    }

    @Test
    void theGbufferTestPackCompilesForBothKinds() throws Exception {
        CompiledPack pack = compile("afterglow-gbuffers-test");
        assertArrayEquals(new int[] {0, 1, 2}, pack.gbufferTargets());
        assertEquals(List.of(DrawKind.TERRAIN, DrawKind.ENTITY, DrawKind.TRANSLUCENT_ENTITY),
            pack.gbufferPrograms().stream().map(GbufferProgram::kind).toList());
        GbufferProgram terrain = pack.gbufferPrograms().get(0);
        assertEquals("gbuffers_terrain", terrain.programName());
        assertArrayEquals(new int[] {0, 1, 2}, terrain.drawBuffers());
        assertEquals(List.of("Sampler0"), terrain.samplers());
        assertEquals(1, pack.programs().size());
    }

    @Test
    void terrainCompilesInEveryVanillaForm() throws Exception {
        GbufferProgram terrain = compile("afterglow-gbuffers-test").gbufferPrograms().get(0);
        for (String defines : List.of("", "#define MULTIDRAW_TERRAIN\n", "#define ALPHA_CUTOUT 0.5\n",
                "#define MULTIDRAW_TERRAIN\n#define ALPHA_CUTOUT 0.1\n")) {
            for (GlslRewriter.Stage stage : List.of(GlslRewriter.Stage.VERTEX, GlslRewriter.Stage.FRAGMENT)) {
                String source = stage == GlslRewriter.Stage.VERTEX ? terrain.vertexSource() : terrain.fragmentSource();
                String expanded = IncludeExpander.expand(PackCompiler.withDefines(source, defines), VanillaStandIns.INCLUDES);
                assertEquals(Optional.empty(), validator.validate(expanded, stage, "terrain"), defines + stage);
            }
        }
    }

    @Test
    void thePassthroughPackUsesOnlyTheMainTarget() throws Exception {
        CompiledPack pack = compile("afterglow-passthrough");
        assertArrayEquals(new int[] {0}, pack.gbufferTargets());
        assertTrue(pack.programs().isEmpty());
        assertEquals(List.of("Sampler2", "Sampler0"), pack.gbufferPrograms().get(0).samplers());
    }

    @Test
    void skippedDrawBuffersMapToTheRightSlots(@TempDir Path tmp) throws Exception {
        java.nio.file.Files.createDirectories(tmp.resolve("shaders"));
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_basic.vsh"), "void main() { gl_Position = ftransform(); }\n");
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_basic.fsh"),
            "/* DRAWBUFFERS:03 */\nvoid main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(0.5); }\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            CompiledPack pack = PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
            assertArrayEquals(new int[] {0, 3}, pack.gbufferTargets());
            assertEquals(11, pack.gbufferPrograms().size(),
                "basic serves every kind: terrain, entities, translucent terrain, three of sky, the hand, two of particles, weather, translucent entities");
            assertTrue(pack.gbufferPrograms().get(0).fragmentSource().contains("layout(location = 1) out vec4 afterglow_out1;"));
        }
    }

    @Test
    void gbufferCompileErrorNamesThePackFileAndLine(@TempDir Path tmp) throws Exception {
        java.nio.file.Files.createDirectories(tmp.resolve("shaders"));
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"), "void main() { gl_Position = ftransform(); }\n");
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"), "void main() {\n  gl_FragData[0] = nope;\n}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            PackException e = assertThrows(PackException.class,
                () -> PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES));
            assertEquals("shaders/gbuffers_terrain.fsh", e.file());
            assertEquals(2, e.line());
        }
    }

    @Test
    void unsupportedSamplerInAGbufferProgramIsAPackError(@TempDir Path tmp) throws Exception {
        java.nio.file.Files.createDirectories(tmp.resolve("shaders"));
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"), "void main() { gl_Position = ftransform(); }\n");
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"),
            "uniform sampler2D depthtex0;\nvoid main() { gl_FragData[0] = texture2D(depthtex0, vec2(0.0)); }\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            PackException e = assertThrows(PackException.class,
                () -> PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES));
            assertTrue(e.getMessage().contains("depthtex0"), e.getMessage());
        }
    }

    // A pack whose gbuffer programs cannot be used still runs its composite and final programs, as in slice 1.

    @Test
    void brokenGbufferProgramFallsBackToPostProcessingOnly(@TempDir Path tmp) throws Exception {
        java.nio.file.Files.createDirectories(tmp.resolve("shaders"));
        java.nio.file.Files.writeString(tmp.resolve("shaders/final.fsh"),
            "uniform sampler2D colortex0;\nvarying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord); }\n");
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"), "void main() { gl_Position = ftransform(); }\n");
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"),
            "/* DRAWBUFFERS:03 */\nuniform sampler2D depthtex0;\nvoid main() { gl_FragData[0] = texture2D(depthtex0, vec2(0.0)); }\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            CompiledPack pack = PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
            assertEquals(1, pack.programs().size());
            assertTrue(pack.gbufferPrograms().isEmpty());
            assertArrayEquals(new int[0], pack.gbufferTargets());
            assertNotNull(pack.gbufferError());
            assertTrue(pack.gbufferError().contains("shaders/gbuffers_terrain.fsh"), pack.gbufferError());
            assertTrue(pack.gbufferError().contains("depthtex0"), pack.gbufferError());
        }
    }

    @Test
    void workingGbufferProgramsReportNoError() throws Exception {
        assertNull(compile("afterglow-gbuffers-test").gbufferError());
        assertNull(compile("afterglow-test").gbufferError());
    }
}
