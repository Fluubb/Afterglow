package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What a gbuffer program may sample besides the game's block atlas and lightmap. */
class GbufferSamplersTest {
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

    /** A fragment stage that writes the given buffers and reads each sampler once. */
    static String fragment(String drawBuffers, String... samplers) {
        StringBuilder sb = new StringBuilder("/* DRAWBUFFERS:" + drawBuffers + " */\n");
        for (String sampler : samplers) {
            sb.append("uniform sampler2D ").append(sampler).append(";\n");
        }
        sb.append("void main() {\n  vec4 c = vec4(0.0);\n");
        for (String sampler : samplers) {
            sb.append("  c += texture2D(").append(sampler).append(", vec2(0.5));\n");
        }
        for (int i = 0; i < drawBuffers.length(); i++) {
            sb.append("  gl_FragData[").append(i).append("] = c;\n");
        }
        return sb.append("}\n").toString();
    }

    static void program(Path tmp, String name, String fragment) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/" + name + ".vsh"), VERTEX);
        Files.writeString(tmp.resolve("shaders/" + name + ".fsh"), fragment);
    }

    static CompiledPack compile(Path tmp) throws Exception {
        try (PackFiles files = PackFiles.open(tmp)) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    static void assertRejected(Path tmp, String sampler, String reason) {
        PackException e = assertThrows(PackException.class, () -> compile(tmp));
        assertTrue(e.getMessage().contains(sampler) && e.getMessage().contains(reason), e.getMessage());
    }

    @Test
    void gbufferProgramsMaySampleNoiseOtherBuffersAndUnknownTextures(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", fragment("02", "noisetex", "gaux2", "mysterytex"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        GbufferProgram terrain = pack.gbufferPrograms().get(0);
        assertTrue(terrain.samplers().containsAll(java.util.List.of("noisetex", "gaux2", "mysterytex")), terrain.samplers().toString());
        assertEquals(1, pack.warnings().size(), pack.warnings().toString());
        assertTrue(pack.warnings().get(0).contains("mysterytex") && pack.warnings().get(0).contains("gbuffers_terrain"));
    }

    @Test
    void theNormalAndSpecularMapsAreReadWithoutAWarning(@TempDir Path tmp) throws Exception {
        // The game has neither map: `normals` reads as a flat surface and `specular` as black, as a resource pack
        // without them gives.
        program(tmp, "gbuffers_terrain", fragment("02", "normals", "specular"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertTrue(pack.gbufferPrograms().get(0).samplers().containsAll(java.util.List.of("normals", "specular")));
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void aGbufferProgramReadsACopyOfWhatItsStageWrites(@TempDir Path a, @TempDir Path b, @TempDir Path c) throws Exception {
        // Sildur's, Insanity, Lite, I Like Vanilla, Pastel: the copy is taken as the stage's pass opens.
        program(a, "gbuffers_terrain", fragment("02", "colortex2"));
        assertReadsCopy(compile(a), 2, "colortex2");
        // The same buffer under its legacy name: it goes by buffer, not by name.
        program(b, "gbuffers_terrain", fragment("02", "gnormal"));
        assertReadsCopy(compile(b), 2, "gnormal");
        // Buffer 0 is not among them: `gcolor` and `colortex0` are the texture being drawn (next test).
        program(c, "gbuffers_terrain", fragment("4", "gaux1"));
        assertReadsCopy(compile(c), 4, "gaux1");
    }

    static void assertReadsCopy(CompiledPack pack, int buffer, String sampler) {
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {buffer}, pack.gbufferPrograms().get(0).readsWhileWritten());
        assertArrayEquals(new int[] {buffer}, pack.readsWhileWritten(dev.afterglow.core.PassStage.OPAQUE));
        assertTrue(pack.warnings().stream().anyMatch(w -> w.contains("colour buffer " + buffer + " (" + sampler + ")")
            && w.contains("as it was when opaque drawing began")), pack.warnings().toString());
    }

    @Test
    void colourBufferZeroInAGbufferProgramIsTheTextureBeingDrawn(@TempDir Path a, @TempDir Path b) throws Exception {
        // The game's own target cannot be read while geometry is drawn into it: OptiFine and Iris give texture
        // unit 0 under these names.
        program(a, "gbuffers_terrain", fragment("3", "colortex0"));
        assertEquals(java.util.List.of("Sampler0"), compile(a).gbufferPrograms().get(0).samplers());
        program(b, "gbuffers_terrain", fragment("3", "gcolor"));
        assertEquals(java.util.List.of("Sampler0"), compile(b).gbufferPrograms().get(0).samplers());
    }

    @Test
    void aBufferAnotherGbufferProgramWritesIsReadAsACopyToo(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", fragment("0", "colortex3"));
        program(tmp, "gbuffers_entities", fragment("03"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {3}, pack.gbufferPrograms().get(0).readsWhileWritten());
        assertArrayEquals(new int[0], pack.gbufferPrograms().get(1).readsWhileWritten());
    }

    @Test
    void depthInTheOpaqueStageIsTheFarPlane(@TempDir Path tmp) throws Exception {
        // The depth being drawn cannot be read; the stage begins with nothing drawn (Lite, Mellow, I Like Vanilla).
        program(tmp, "gbuffers_terrain", fragment("0", "depthtex1"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.contains("gbuffers_terrain reads depthtex1 as the far plane")),
            pack.warnings().toString());
    }

    @Test
    void aProgramSamplingOnlyTheAtlasWarnsAboutNothing(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", fragment("0", "texture"));
        CompiledPack pack = compile(tmp);
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
        assertEquals(java.util.List.of("Sampler0"), pack.gbufferPrograms().get(0).samplers());
    }
}
