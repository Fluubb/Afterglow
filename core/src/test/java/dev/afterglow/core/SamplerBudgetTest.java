package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A renderer with a fixed number of texture units cannot run a program that samples more textures than that. */
class SamplerBudgetTest {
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

    /** A fragment stage that samples the first count of: eight colour buffers, two depths, noise, three shadow textures. */
    static String sampling(int count) {
        String[] all = {"colortex0", "colortex1", "colortex2", "colortex3", "colortex4", "colortex5", "colortex6", "colortex7",
            "depthtex0", "depthtex1", "noisetex", "shadowtex0", "shadowtex1", "shadowcolor0"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append("uniform sampler2D ").append(all[i]).append(";\n");
        }
        sb.append("void main() {\n  vec4 c = vec4(0.0);\n");
        for (int i = 0; i < count; i++) {
            sb.append("  c += texture2D(").append(all[i]).append(", vec2(0.5));\n");
        }
        return sb.append("  gl_FragData[0] = c;\n}\n").toString();
    }

    static CompiledPack compile(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    @Test
    void aProgramWithinTheBudgetIsFine(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", sampling(12));
        assertEquals(Optional.empty(), SamplerBudget.firstOver(compile(tmp), 12));
    }

    @Test
    void aFullScreenProgramOverTheBudgetIsNamedWithItsCount(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/composite.fsh", sampling(3));
        write(tmp, "shaders/final.fsh", sampling(14));
        String problem = SamplerBudget.firstOver(compile(tmp), 12).orElseThrow();
        assertTrue(problem.contains("final") && problem.contains("14") && problem.contains("12"), problem);
        // The same pack on a renderer with room for it.
        assertEquals(Optional.empty(), SamplerBudget.firstOver(compile(tmp), 16));
    }

    @Test
    void deferredProgramsCountToo(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/deferred.fsh", sampling(13));
        write(tmp, "shaders/final.fsh", sampling(1));
        assertTrue(SamplerBudget.firstOver(compile(tmp), 12).orElseThrow().contains("deferred"));
    }

    @Test
    void geometryProgramsLeaveRoomForTheGamesOwnTextures(@TempDir Path tmp) throws Exception {
        // noisetex, three shadow textures and four names Afterglow has no texture for: eight of the pack's own.
        write(tmp, "shaders/gbuffers_terrain.vsh", VERTEX);
        write(tmp, "shaders/gbuffers_terrain.fsh", """
            uniform sampler2D noisetex;
            uniform sampler2D shadowtex0;
            uniform sampler2D shadowtex1;
            uniform sampler2D shadowcolor0;
            uniform sampler2D specular;
            uniform sampler2D normals;
            uniform sampler2D colortex8;
            uniform sampler2D colortex9;
            void main() {
              gl_FragData[0] = texture2D(noisetex, vec2(0.5)) + texture2D(shadowtex0, vec2(0.5)) + texture2D(shadowtex1, vec2(0.5))
                + texture2D(shadowcolor0, vec2(0.5)) + texture2D(specular, vec2(0.5)) + texture2D(normals, vec2(0.5))
                + texture2D(colortex8, vec2(0.5)) + texture2D(colortex9, vec2(0.5));
            }
            """);
        CompiledPack pack = compile(tmp);
        assertEquals(8, pack.gbufferPrograms().get(0).samplers().size());
        // Eight of the pack's and three of the game's (atlas, lightmap, the terrain vertex buffer) fit in twelve...
        assertEquals(Optional.empty(), SamplerBudget.firstOver(pack, 12));
        // ...and not in ten.
        String problem = SamplerBudget.firstOver(pack, 10).orElseThrow();
        assertTrue(problem.contains("gbuffers_terrain") && problem.contains("11"), problem);
    }

    @Test
    void theShadowProgramCountsToo(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", sampling(1));
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh", """
            uniform sampler2D noisetex;
            uniform sampler2D specular;
            void main() { gl_FragData[0] = texture2D(noisetex, vec2(0.5)) + texture2D(specular, vec2(0.5)); }
            """);
        assertTrue(SamplerBudget.firstOver(compile(tmp), 4).orElseThrow().contains("shadow"));
        assertEquals(Optional.empty(), SamplerBudget.firstOver(compile(tmp), 5));
    }
}
