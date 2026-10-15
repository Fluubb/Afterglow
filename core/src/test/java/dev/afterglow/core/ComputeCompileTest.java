package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ComputeCompileTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static final String COMPUTE = """
        #version 430 compatibility
        layout (local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
        const ivec3 workGroups = ivec3(1, 1, 1);
        writeonly uniform uimage3D copy_img;
        uniform usampler3D voxel_sampler;
        uniform vec3 cameraPosition;
        uniform float framemod2;
        shared uint scratch[8];
        void main() {
            ivec3 p = ivec3(gl_GlobalInvocationID);
            scratch[gl_LocalInvocationID.x] = 1u;
            barrier();
            imageStore(copy_img, p, texelFetch(voxel_sampler, p, 0) + uvec4(uint(cameraPosition.x + framemod2)));
        }
        """;

    static Path pack(Path root, boolean withCompute) throws Exception {
        ShadowCompileTest.write(root, "shaders/shaders.properties", """
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.copy_img = copy_sampler red_integer r16ui unsigned_int true false 8 8 8
            uniform.float.framemod2 = frameCounter % 2
            """);
        ShadowCompileTest.write(root, "shaders/shadow.vsh", ShadowCompileTest.VERTEX);
        ShadowCompileTest.write(root, "shaders/shadow.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        ShadowCompileTest.write(root, "shaders/final.fsh", ShadowCompileTest.FINAL);
        if (withCompute) {
            ShadowCompileTest.write(root, "shaders/shadowcomp.csh", COMPUTE);
            ShadowCompileTest.write(root, "shaders/shadowcomp2.csh", COMPUTE);
        }
        return root;
    }

    static PackCompiler.CompiledPack compile(Path root, Map<String, String> macros) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            ShaderPack pack = ShaderPackLoader.load("p", files, new LoadContext("minecraft:overworld", Map.of(), macros));
            return PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES);
        }
    }

    @Test
    void shadowcompProgramsCompileInOrder(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack c = compile(pack(tmp, true), Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.computeError());
        assertEquals(java.util.List.of("shadowcomp", "shadowcomp2"),
            c.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
        PackCompiler.ComputeProgram p = c.computePrograms().get(0);
        assertTrue(p.source().startsWith("#version 430\n"), p.source());
        assertTrue(p.source().contains("layout(std140, set = 0, binding = 0) uniform AfterglowUniforms"), p.source());
        assertTrue(p.source().contains("layout(set = 1, binding = 2, r16ui) uniform uimage3D copy_img;"), p.source());
        assertTrue(p.usesUniformBlock());
        assertArrayEquals(new int[] {1, 1, 1}, p.dispatch().groups(100, 100));
        assertEquals(2, c.images().images().size());
    }

    @Test
    void withoutTheFeatureComputeIsNotLoaded(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack c = compile(pack(tmp, true), Map.of());
        assertTrue(c.computePrograms().isEmpty());
        assertTrue(c.warnings().stream().anyMatch(w -> w.contains("shadowcomp")), c.warnings().toString());
    }

    @Test
    void aComputeProgramThatSamplesAColourBufferFails(@TempDir Path tmp) throws Exception {
        pack(tmp, false);
        ShadowCompileTest.write(tmp, "shaders/shadowcomp.csh", """
            #version 430
            layout(local_size_x = 1) in;
            uniform sampler2D colortex0;
            writeonly uniform uimage3D copy_img;
            void main() { imageStore(copy_img, ivec3(0), uvec4(texture(colortex0, vec2(0.5)).r)); }
            """);
        PackCompiler.CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertTrue(c.computePrograms().isEmpty());
        assertNotNull(c.computeError());
        assertTrue(c.computeError().contains("colortex0"), c.computeError());
    }

    @Test
    void aDisabledShadowcompIsNotLoaded(@TempDir Path tmp) throws Exception {
        pack(tmp, true);
        ShadowCompileTest.write(tmp, "shaders/shaders.properties", """
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.copy_img = copy_sampler red_integer r16ui unsigned_int true false 8 8 8
            uniform.float.framemod2 = frameCounter % 2
            program.shadowcomp.enabled = false
            """);
        PackCompiler.CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertEquals(java.util.List.of("shadowcomp2"), c.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
    }
}
