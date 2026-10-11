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
    void aClipDepthThePackWritesItselfIsConvertedFromTheLegacyConvention(@TempDir Path tmp) throws Exception {
        // Complementary's rain: drawn at legacy clip z 0, in front of nearly everything, and sorted by distance later.
        write(tmp, "shaders/gbuffers_weather.vsh", """
            void main() {
                gl_Position = ftransform();
                if (gl_Position.z == 0.0) gl_Position.w = 1.0;
                gl_Position.z = 0.0;
                gl_Position.z *= 1.0;
            }
            """);
        write(tmp, "shaders/gbuffers_weather.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        write(tmp, "shaders/gbuffers_particles.vsh", "void main() { gl_Position = ftransform();\n  gl_Position . z = max(0.25, (0.5 + 0.5)) ;\n"
            + "  gl_Position.z = gl_Position.z * 0.2;\n  for (int i = 0; i < 1; gl_Position.z = 0.5) { i++; }\n  gl_Position.z = 0.1, gl_Position.x = 0.0; }\n");
        write(tmp, "shaders/gbuffers_particles.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        write(tmp, "shaders/gbuffers_terrain.vsh", "void main() { gl_Position = ftransform(); gl_Position.z = 0.25; }\n");
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        write(tmp, "shaders/gbuffers_entities.vsh", VERTEX);
        write(tmp, "shaders/gbuffers_entities.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        write(tmp, "shaders/shadow.vsh", "void main() { gl_Position = ftransform(); gl_Position.z = 0.5; }\n");
        write(tmp, "shaders/shadow.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertTrue(pack.warnings().stream().noneMatch(w -> w.contains("is not used")), pack.warnings().toString());
        java.util.function.Function<DrawKind, GbufferProgram> of =
            kind -> pack.gbufferPrograms().stream().filter(g -> g.kind() == kind).findFirst().orElseThrow();
        // The whole line: scale and offset swapped would be a different conversion.
        String helper = "float afterglow_legacyClipZ(float z, float w) { return (z - w * afterglow_u_afterglowClipOffset)"
            + " / afterglow_u_afterglowClipScale; }";

        GbufferProgram weather = of.apply(DrawKind.WEATHER);
        assertTrue(weather.vertexSource().contains(helper), weather.vertexSource());
        assertTrue(weather.vertexSource().contains("gl_Position.z = afterglow_legacyClipZ(0.0, gl_Position.w);"), weather.vertexSource());
        // A comparison and a compound assignment are not assignments of a legacy value.
        assertTrue(weather.vertexSource().contains("if (gl_Position.z == 0.0)") && weather.vertexSource().contains("gl_Position.z *= 1.0;"));
        assertTrue(weather.usesUniformBlock());

        String particles = of.apply(DrawKind.PARTICLE).vertexSource();
        assertTrue(particles.contains("afterglow_legacyClipZ(max(0.25, (0.5 + 0.5)) , gl_Position.w);"), particles);
        // A value computed from the game's own depth is not a legacy value; nor is anything the scan cannot bound.
        assertTrue(particles.contains("gl_Position.z = gl_Position.z * 0.2;"), particles);
        assertTrue(particles.contains("gl_Position.z = 0.5) { i++; }"), particles);
        assertTrue(particles.contains("gl_Position.z = 0.1, gl_Position.x = 0.0;"), particles);
        assertTrue(of.apply(DrawKind.TERRAIN).vertexSource().contains("afterglow_legacyClipZ(0.25, gl_Position.w);"));

        // A program that leaves the depth alone gets no helper, and the shadow pass keeps the legacy convention.
        assertFalse(of.apply(DrawKind.ENTITY).vertexSource().contains("afterglow_legacyClipZ"));
        assertFalse(pack.shadowProgram().vertexSource().contains("afterglow_legacyClipZ"));
    }

    @Test
    void theClipConversionIsTheInverseOfTheConventions() {
        Matrix4f reversed = new Matrix4f().setPerspective((float) Math.toRadians(70), 16f / 9f, 256f, 0.05f, true);
        FrameState state = FrameStates.compute(new FrameInputs(1920, 1080, reversed, true, new Matrix4f(), new Vector3f(),
            256f, 6000L, 0f, 0, 0, 0.016f, 1f, 8f, 136f, null, 0, 240, 0.5f, 192f, null), null);
        assertEquals(-2f, state.afterglowClipScale());
        assertEquals(1f, state.afterglowClipOffset());
        // Legacy clip z 0 with w 2 is the middle of the depth range: stored depth 0.5 either way round.
        float w = 2f;
        assertEquals(0.5f * w, (0f - w * state.afterglowClipOffset()) / state.afterglowClipScale(), 0f);
        // The legacy near plane (z = -w) is the game's 1 when depth is reversed.
        assertEquals(1f * w, (-w - w * state.afterglowClipOffset()) / state.afterglowClipScale(), 0f);
        assertTrue(UniformLayout.STANDARD.has("afterglowClipScale") && UniformLayout.STANDARD.has("afterglowClipOffset"));
        assertEquals(928, UniformLayout.STANDARD.offsetOf("afterglowViewBob"), "the two floats fit in the block's padding");
        // OpenGL's own convention, -1 to 1 and not reversed: the conversion is the identity.
        Matrix4f legacy = new Matrix4f().setPerspective((float) Math.toRadians(70), 16f / 9f, 0.05f, 256f, false);
        FrameState plain = FrameStates.compute(new FrameInputs(1920, 1080, legacy, false, new Matrix4f(), new Vector3f(),
            256f, 6000L, 0f, 0, 0, 0.016f, 1f, 8f, 136f, null, 0, 240, 0.5f, 192f, null), null);
        assertEquals(0.3f, (0.3f - w * plain.afterglowClipOffset()) / plain.afterglowClipScale(), 0f);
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
