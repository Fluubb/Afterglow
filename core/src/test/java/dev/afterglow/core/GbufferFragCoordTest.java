package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Packs rebuild a fragment's position from gl_FragCoord, expecting depth from 0 at the near plane to 1 at the
 * far plane. The game's main pass may store it the other way round, so geometry programs get it converted.
 */
class GbufferFragCoordTest {
    static final String VERTEX = "void main() { gl_Position = ftransform(); }\n";
    static final String USES_DEPTH = "void main() { gl_FragData[0] = vec4(gl_FragCoord.xy / 100.0, gl_FragCoord.z, 1.0); }\n";
    static final String CONVERSION = "gl_FragCoord.z * afterglow_u_afterglowDepthScale + afterglow_u_afterglowDepthOffset";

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
    void aGbufferProgramReadsDepthInTheLegacyConvention(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/gbuffers_terrain.vsh", VERTEX);
        write(tmp, "shaders/gbuffers_terrain.fsh", USES_DEPTH);
        write(tmp, "shaders/gbuffers_entities.vsh", VERTEX);
        write(tmp, "shaders/gbuffers_entities.fsh", USES_DEPTH);
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        // Terrain, entities, and the entity program again for translucent entities.
        assertEquals(3, pack.gbufferPrograms().size());
        for (GbufferProgram program : pack.gbufferPrograms()) {
            assertTrue(program.fragmentSource().contains(CONVERSION), program.fragmentSource());
            assertTrue(program.fragmentSource().contains("afterglow_FragCoord.z"), program.fragmentSource());
            // The conversion reads the uniform block even though the pack's own code reads no uniform.
            assertTrue(program.usesUniformBlock());
        }
    }

    @Test
    void aGlobalInitialisedFromTheFragmentCoordinateSeesTheRealOne(@TempDir Path tmp) throws Exception {
        // Packs do this (Complementary: "ivec2 texelCoord = ivec2(gl_FragCoord.xy);"). Global initialisers run
        // before main, so the converted coordinate must be an expression, not a variable that main fills in.
        write(tmp, "shaders/gbuffers_terrain.vsh", VERTEX);
        write(tmp, "shaders/gbuffers_terrain.fsh", """
            ivec2 texelCoord = ivec2(gl_FragCoord.xy);
            float depthHere = gl_FragCoord.z;
            void main() { gl_FragData[0] = vec4(vec2(texelCoord) / 100.0, depthHere, 1.0); }
            """);
        GbufferProgram program = compile(tmp).gbufferPrograms().get(0);
        String source = program.fragmentSource();
        assertTrue(source.contains("#define afterglow_FragCoord vec4(gl_FragCoord.xy, " + CONVERSION + ", gl_FragCoord.w)"), source);
        assertFalse(source.contains("afterglow_FragCoord ="), "nothing may assign it: " + source);
        assertFalse(source.contains("vec4 afterglow_FragCoord;"), source);
    }

    @Test
    void aProgramThatDoesNotReadItIsUntouched(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/gbuffers_terrain.vsh", VERTEX);
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        GbufferProgram program = compile(tmp).gbufferPrograms().get(0);
        assertFalse(program.fragmentSource().contains("afterglowDepthScale"), program.fragmentSource());
        assertFalse(program.usesUniformBlock());
    }

    @Test
    void theShadowPassAlreadyStoresLegacyDepth(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh", USES_DEPTH);
        CompiledPack pack = compile(tmp);
        assertNull(pack.shadowError());
        assertFalse(pack.shadowProgram().fragmentSource().contains("afterglowDepthScale"), pack.shadowProgram().fragmentSource());
        assertTrue(pack.shadowProgram().fragmentSource().contains("#define afterglow_FragCoord gl_FragCoord\n"));
    }

    @Test
    void fullScreenProgramsKeepTheirFragmentCoordinate(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "void main() { gl_FragColor = vec4(gl_FragCoord.xy / 100.0, 0.0, 1.0); }\n");
        String source = compile(tmp).programs().get(0).fragmentSource();
        assertTrue(source.contains("gl_FragCoord.xy"), source);
        assertFalse(source.contains("afterglow_FragCoord"), source);
    }

    @Test
    void theConversionFollowsTheGamesDepthConvention() {
        // Reversed depth from 0 to 1, as the game uses on this renderer: legacy depth is 1 - stored depth.
        Matrix4f reversed = new Matrix4f().setPerspective((float) Math.toRadians(70), 16f / 9f, 256f, 0.05f, true);
        FrameState state = FrameStates.compute(new FrameInputs(1920, 1080, reversed, true, new Matrix4f(), new Vector3f(),
            256f, 6000L, 0f, 0, 0, 0.016f, 1f, 8f, 136f, null, 0, 240, 0.5f, 192f, null), null);
        assertEquals(-1f, state.afterglowDepthScale());
        assertEquals(1f, state.afterglowDepthOffset());
        // The legacy convention itself needs no conversion.
        Matrix4f legacy = new Matrix4f().setPerspective((float) Math.toRadians(70), 16f / 9f, 0.05f, 256f, false);
        FrameState plain = FrameStates.compute(new FrameInputs(1920, 1080, legacy, false, new Matrix4f(), new Vector3f(),
            256f, 6000L, 0f, 0, 0, 0.016f, 1f, 8f, 136f, null, 0, 240, 0.5f, 192f, null), null);
        assertEquals(1f, plain.afterglowDepthScale());
        assertEquals(0f, plain.afterglowDepthOffset());
        assertTrue(UniformLayout.STANDARD.has("afterglowDepthScale") && UniformLayout.STANDARD.has("afterglowDepthOffset"));
    }
}
