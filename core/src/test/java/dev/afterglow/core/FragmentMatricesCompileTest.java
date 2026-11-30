package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The fixed-function matrices named in fragment stages, as Bloop's shared library does in every program: they compile
 * in full-screen, geometry and shadow programs.
 */
class FragmentMatricesCompileTest {
    static final String LIBRARY = """
        vec4 toClip(vec3 p) { return vec4(gl_ProjectionMatrix[0].x * p.x, gl_ProjectionMatrix[1].y * p.y, p.z, 1.0)
            + gl_ModelViewProjectionMatrix * vec4(p, 1.0) + gl_ModelViewMatrix * vec4(gl_NormalMatrix * p, 0.0); }
        """;

    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    @Test
    void matricesCompileInEveryKindOfFragmentStage(@TempDir Path tmp) throws Exception {
        ShadowCompileTest.write(tmp, "shaders/final.fsh", "uniform sampler2D colortex0;\n" + LIBRARY
            + "void main() { gl_FragColor = texture2D(colortex0, vec2(0.5)) + toClip(vec3(1.0)); }\n");
        ShadowCompileTest.write(tmp, "shaders/gbuffers_terrain.vsh", ShadowCompileTest.VERTEX);
        ShadowCompileTest.write(tmp, "shaders/gbuffers_terrain.fsh", LIBRARY
            + "void main() { gl_FragData[0] = toClip(vec3(1.0)); }\n");
        ShadowCompileTest.write(tmp, "shaders/shadow.vsh", ShadowCompileTest.VERTEX);
        ShadowCompileTest.write(tmp, "shaders/shadow.fsh", LIBRARY + "void main() { gl_FragData[0] = toClip(vec3(1.0)); }\n");
        CompiledPack pack;
        try (PackFiles files = PackFiles.open(tmp)) {
            pack = PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
        assertNull(pack.gbufferError(), pack.gbufferError());
        assertNull(pack.shadowError(), pack.shadowError());
        assertFalse(pack.gbufferPrograms().isEmpty());
        assertNotNull(pack.shadowProgram());
    }

    @Test
    void aRedefinedMacroCompilesAndErrorsKeepTheirLines(@TempDir Path tmp) throws Exception {
        ShadowCompileTest.write(tmp, "shaders/final.fsh", "uniform sampler2D colortex0;\n#define TILT 0.5\n"
            + "#define TILT 0.25\nvoid main() { gl_FragColor = texture2D(colortex0, vec2(TILT)); }\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
        ShadowCompileTest.write(tmp, "shaders/final.fsh", "uniform sampler2D colortex0;\n#define TILT 0.5\n"
            + "#define TILT 0.25\n\nvoid main() { gl_FragColor = undefinedThing; }\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class,
                () -> PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES));
            assertTrue(e.getMessage().contains("final.fsh:5"), e.getMessage());
        }
    }
}
