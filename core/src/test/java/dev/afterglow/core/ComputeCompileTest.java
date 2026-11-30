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
    void aComputeProgramSamplesTheGamesTexturesInSetZero(@TempDir Path tmp) throws Exception {
        pack(tmp, false);
        ShadowCompileTest.write(tmp, "shaders/shadowcomp.csh", """
            #version 430
            layout(local_size_x = 1) in;
            uniform sampler2D noisetex;
            uniform sampler2D colortex0, shadowtex0;
            uniform sampler2D unused;
            writeonly uniform uimage3D copy_img;
            void main() {
                vec4 v = texture(colortex0, vec2(0.5)) + texture2D(noisetex, vec2(0.5)) + texture(shadowtex0, vec2(0.5));
                imageStore(copy_img, ivec3(0), uvec4(v.r));
            }
            """);
        PackCompiler.CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.computeError());
        PackCompiler.ComputeProgram p = c.computePrograms().get(0);
        // Binding 0 is the uniform block; the samplers follow in the order the program declares them.
        assertEquals(java.util.List.of("noisetex", "colortex0", "shadowtex0"), p.samplers());
        assertTrue(p.source().contains("layout(set = 0, binding = 1) uniform sampler2D noisetex;"), p.source());
        assertTrue(p.source().contains("layout(set = 0, binding = 2) uniform sampler2D colortex0;"), p.source());
        assertTrue(p.source().contains("layout(set = 0, binding = 3) uniform sampler2D shadowtex0;"), p.source());
    }

    @Test
    void anUnmade3dTextureAComputeProgramSamplesReadsAsZero(@TempDir Path tmp) throws Exception {
        pack(tmp, false);
        ShadowCompileTest.write(tmp, "shaders/shadowcomp.csh", """
            #version 430
            layout(local_size_x = 1) in;
            uniform sampler3D other;
            writeonly uniform uimage3D copy_img;
            void main() { imageStore(copy_img, ivec3(0), uvec4(texture(other, vec3(0.5)).r)); }
            """);
        PackCompiler.CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        // `other` is only sampled, so a one-voxel placeholder stands in for it (an unbound sampler on Iris).
        assertNull(c.computeError(), c.computeError());
        assertTrue(c.warnings().stream().anyMatch(w -> w.contains("sampler other") && w.contains("reads as zero")),
            c.warnings().toString());
    }

    @Test
    void aComputeProgramUsesTheStorageBuffers(@TempDir Path tmp) throws Exception {
        pack(tmp, false);
        ShadowCompileTest.write(tmp, "shaders/shaders.properties", """
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.copy_img = copy_sampler red_integer r16ui unsigned_int true false 8 8 8
            bufferObject.0 = 16
            """);
        ShadowCompileTest.write(tmp, "shaders/shadowcomp.csh", """
            #version 430
            layout(local_size_x = 1) in;
            layout(std430, binding = 0) buffer counter { uint faces; } faceCount;
            void main() { atomicAdd(faceCount.faces, 1u); }
            """);
        PackCompiler.CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.computeError());
        assertTrue(c.computePrograms().get(0).source().contains("layout(std430, set = 1, binding = 4) buffer counter"),
            c.computePrograms().get(0).source());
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

    static java.util.List<String> beginNames(PackCompiler.CompiledPack c) {
        return c.beginPrograms().stream().map(PackCompiler.ComputeProgram::name).toList();
    }

    @Test
    void loadsBeginProgramsInOrder(@TempDir Path tmp) throws Exception {
        pack(tmp, false);
        ShadowCompileTest.write(tmp, "shaders/begin1.csh", COMPUTE);
        ShadowCompileTest.write(tmp, "shaders/begin.csh", COMPUTE);
        PackCompiler.CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.beginError());
        assertEquals(java.util.List.of("begin", "begin1"), beginNames(c));
        assertTrue(c.computePrograms().isEmpty(), "begin programs are not shadowcomp programs");
        assertTrue(c.beginPrograms().get(0).source().contains("uniform uimage3D copy_img;"));
    }

    @Test
    void beginRunsWithoutAShadowProgram(@TempDir Path tmp) throws Exception {
        ShadowCompileTest.write(tmp, "shaders/shaders.properties", """
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.copy_img = copy_sampler red_integer r16ui unsigned_int true false 8 8 8
            uniform.float.framemod2 = frameCounter % 2
            """);
        ShadowCompileTest.write(tmp, "shaders/final.fsh", ShadowCompileTest.FINAL);
        ShadowCompileTest.write(tmp, "shaders/begin.csh", COMPUTE);
        PackCompiler.CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.shadowProgram());
        assertEquals(java.util.List.of("begin"), beginNames(c));
    }

    @Test
    void beginNeedsTheImages(@TempDir Path tmp) throws Exception {
        pack(tmp, false);
        ShadowCompileTest.write(tmp, "shaders/begin.csh", COMPUTE);
        PackCompiler.CompiledPack c = compile(tmp, Map.of());
        assertTrue(c.beginPrograms().isEmpty());
        assertTrue(c.warnings().stream().anyMatch(w -> w.startsWith("begin is not run")), c.warnings().toString());
    }

    @Test
    void beginFollowsTheDimensionFolder(@TempDir Path tmp) throws Exception {
        pack(tmp, false);
        ShadowCompileTest.write(tmp, "shaders/begin.csh", COMPUTE);
        ShadowCompileTest.write(tmp, "shaders/world-1/begin.csh", COMPUTE.replace("uvec4(uint(", "uvec4(7u + uint("));
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files, new LoadContext("minecraft:the_nether", Map.of(),
                Map.of(IrisFeatures.CUSTOM_IMAGES, "")));
            PackCompiler.CompiledPack c = PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES);
            assertEquals(java.util.List.of("begin"), beginNames(c));
            assertTrue(c.beginPrograms().get(0).source().contains("7u + uint("), "the Nether's own begin program");
        }
    }

    @Test
    void aDisabledBeginIsNotLoaded(@TempDir Path tmp) throws Exception {
        pack(tmp, false);
        ShadowCompileTest.write(tmp, "shaders/begin.csh", COMPUTE);
        ShadowCompileTest.write(tmp, "shaders/shaders.properties", """
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.copy_img = copy_sampler red_integer r16ui unsigned_int true false 8 8 8
            uniform.float.framemod2 = frameCounter % 2
            program.begin.enabled = false
            """);
        assertTrue(compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, "")).beginPrograms().isEmpty());
    }

    @Test
    void theBeginTestPackCompiles() throws Exception {
        Path root = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-begin-test");
        PackCompiler.CompiledPack c = compile(root, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.beginError(), c.beginError());
        assertEquals(java.util.List.of("begin"), beginNames(c));
        assertEquals(java.util.List.of(), c.warnings());
    }

    static final String DEPTH_READER = """
        #version 430
        layout(local_size_x = 8, local_size_y = 8) in;
        const vec2 workGroupsRender = vec2(0.5, 0.5);
        uniform sampler2D depthtex0;
        writeonly uniform image2D clouds_img;
        void main() {
            ivec2 p = ivec2(gl_GlobalInvocationID.xy);
            imageStore(clouds_img, p, vec4(texelFetch(depthtex0, p * 2, 0).r));
        }
        """;

    /**
     * A pack in a fresh folder with deferred1.fsh, final.fsh and a half-size relative image, plus the given files;
     * compiled with custom images on unless customImages is false.
     */
    static PackCompiler.CompiledPack compileTestPack(Map<String, String> extra, boolean customImages) throws Exception {
        Path root = java.nio.file.Files.createTempDirectory("afterglow-pass-compute");
        ShadowCompileTest.write(root, "shaders/shaders.properties",
            "image.clouds_img = clouds_sampler rgba rgba16f half_float false true 0.5 0.5\n");
        ShadowCompileTest.write(root, "shaders/deferred1.fsh", """
            uniform sampler2D clouds_sampler;
            void main() { gl_FragData[0] = texture(clouds_sampler, vec2(0.5)); }
            """);
        ShadowCompileTest.write(root, "shaders/final.fsh", ShadowCompileTest.FINAL);
        for (Map.Entry<String, String> file : extra.entrySet()) {
            ShadowCompileTest.write(root, file.getKey(), file.getValue());
        }
        return compile(root, customImages ? Map.of(IrisFeatures.CUSTOM_IMAGES, "") : Map.of());
    }

    static PackCompiler.CompiledPack compileTestPack(Map<String, String> extra) throws Exception {
        return compileTestPack(extra, true);
    }

    @Test
    void computeProgramsRunBeforeTheirPass() throws Exception {
        PackCompiler.CompiledPack pack = compileTestPack(Map.of(
            "shaders/deferred1_b.csh", "#version 430\nlayout(local_size_x=8,local_size_y=8) in;\nvoid main(){}\n",
            "shaders/deferred1_a.csh", "#version 430\nlayout(local_size_x=8,local_size_y=8) in;\nconst vec2 workGroupsRender = vec2(0.5, 0.5);\nvoid main(){}\n"));
        assertEquals(java.util.List.of("deferred1_a", "deferred1_b"),
            pack.passComputePrograms().get("deferred1").stream().map(PackCompiler.ComputeProgram::name).toList());
        assertEquals(0.5f, pack.passComputePrograms().get("deferred1").get(0).dispatch().renderX());
        assertEquals(java.util.Set.of("deferred1"), pack.passComputePrograms().keySet());
        assertTrue(pack.computePrograms().isEmpty() && pack.beginPrograms().isEmpty());
    }

    @Test
    void passComputeProgramsCanReadTheDepth() throws Exception {
        PackCompiler.CompiledPack pack = compileTestPack(Map.of("shaders/deferred1_a.csh", DEPTH_READER));
        assertNull(pack.passComputeError(), pack.passComputeError());
        PackCompiler.ComputeProgram program = pack.passComputePrograms().get("deferred1").get(0);
        assertTrue(program.samplers().contains("depthtex0"), program.samplers().toString());
        assertTrue(program.source().contains("uniform image2D clouds_img;"), program.source());
    }

    @Test
    void passComputeProgramsNeedImages() throws Exception {
        PackCompiler.CompiledPack pack = compileTestPack(Map.of("shaders/deferred1_a.csh", DEPTH_READER), false);
        assertTrue(pack.passComputePrograms().isEmpty());
        assertEquals(1, pack.warnings().stream().filter(w -> w.contains("deferred1_a")).count(), pack.warnings().toString());
    }

    @Test
    void aDisabledPassComputeProgramIsNotLoaded() throws Exception {
        PackCompiler.CompiledPack pack = compileTestPack(Map.of(
            "shaders/composite_a.csh", DEPTH_READER,
            "shaders/composite_c.csh", DEPTH_READER,
            "shaders/composite.fsh", ShadowCompileTest.FINAL,
            "shaders/shaders.properties", "image.clouds_img = clouds_sampler rgba rgba16f half_float false true 0.5 0.5\n"
                + "program.composite_a.enabled = false\n"));
        assertEquals(java.util.List.of("composite_c"),
            pack.passComputePrograms().get("composite").stream().map(PackCompiler.ComputeProgram::name).toList());
    }

    @Test
    void aPassComputeProgramWithoutItsPassIsReported() throws Exception {
        PackCompiler.CompiledPack pack = compileTestPack(Map.of("shaders/composite7_a.csh", DEPTH_READER));
        assertTrue(pack.passComputePrograms().isEmpty());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.startsWith("composite7_a is not run")), pack.warnings().toString());
    }
}
