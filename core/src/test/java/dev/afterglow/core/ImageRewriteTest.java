package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ImageRewriteTest {
    static ShadercValidator validator;
    static Map<String, ImageDirectives.Binding> images;

    @BeforeAll
    static void open() throws Exception {
        validator = new ShadercValidator();
        images = ImageDirectives.parse("""
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.light_img = light_sampler rgba rgba16f half_float false false 8 8 8
            """).bindings();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static final String SHADOW_VERTEX = """
        #version 120
        #extension GL_ARB_shader_image_load_store : enable
        writeonly uniform uimage3D voxel_img;
        void main() {
            gl_Position = ftransform();
            imageStore(voxel_img, ivec3(1, 2, 3), uvec4(7u, 0u, 0u, 0u));
        }
        """;

    @Test
    void aStoredImageIsDeclaredInSetOneWithItsFormat() throws Exception {
        GlslRewriter.Result r = GlslRewriter.rewriteGbuffer(SHADOW_VERTEX, Stage.VERTEX, VertexLayout.shadow(), new int[0],
            GlslRewriter.Varyings.NONE, Map.of(), images);
        assertTrue(r.source().startsWith("#version 430\n"), r.source());
        assertTrue(r.source().contains("writeonly layout(set = 1, binding = 0, r16ui) uniform uimage3D voxel_img;"), r.source());
        assertFalse(r.source().contains("GL_ARB_shader_image_load_store"), r.source());
        assertFalse(r.samplers().contains("voxel_img"));
        String full = IncludeExpander.expand(PackCompiler.withDefines(r.source(), "#define MULTIDRAW_TERRAIN\n"), VanillaStandIns.INCLUDES);
        assertEquals(java.util.Optional.empty(), validator.validate(full, Stage.VERTEX, "shadow"));
    }

    @Test
    void aSampledImageIsDeclaredInSetOneAndIsNotAGameSampler() throws Exception {
        String fragment = """
            #version 120
            uniform usampler3D voxel_sampler;
            uniform sampler3D light_sampler;
            uniform sampler2D colortex0;
            varying vec2 texcoord;
            void main() {
                uint v = texelFetch(voxel_sampler, ivec3(0), 0).r;
                gl_FragColor = texture2D(colortex0, texcoord) + texture(light_sampler, vec3(0.5)) * float(v);
            }
            """;
        GlslRewriter.Result r = GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), images);
        assertTrue(r.source().contains("layout(set = 1, binding = 1) uniform usampler3D voxel_sampler;"), r.source());
        assertTrue(r.source().contains("layout(set = 1, binding = 3) uniform sampler3D light_sampler;"), r.source());
        assertEquals(java.util.List.of("colortex0"), r.samplers());
        assertEquals(java.util.Optional.empty(), validator.validate(r.source(), Stage.FRAGMENT, "composite"));
    }

    @Test
    void anUnusedImageIsDropped() throws Exception {
        String fragment = "#version 120\nuniform usampler3D voxel_sampler;\nvoid main() { gl_FragColor = vec4(1.0); }\n";
        GlslRewriter.Result r = GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), images);
        assertFalse(r.source().contains("voxel_sampler;"), r.source());
        assertTrue(r.source().startsWith("#version 330\n"), r.source());
    }

    static final Map<String, ImageDirectives.Binding> WITH_BUFFER;
    static {
        try {
            WITH_BUFFER = ImageDirectives.parse("""
                image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
                bufferObject.0 = 4096
                """).bindings();
        } catch (PackException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void aDeclaredBufferIsPlacedInSetOne() throws Exception {
        String vertex = """
            #version 120
            #extension GL_ARB_shader_storage_buffer_object : enable
            #define SSBO_QUALIFIER
            layout(std430, binding = 0) SSBO_QUALIFIER buffer blockDataBuffer {
                uvec4 data[];
            } blockDataSSBO;
            void main() {
                gl_Position = ftransform();
                blockDataSSBO.data[gl_VertexID] = uvec4(1u);
            }
            """;
        GlslRewriter.Result r = GlslRewriter.rewriteGbuffer(vertex, Stage.VERTEX, VertexLayout.shadow(), new int[0],
            GlslRewriter.Varyings.NONE, Map.of(), WITH_BUFFER);
        assertTrue(r.source().startsWith("#version 430\n"), r.source());
        assertTrue(r.source().contains("layout(std430, set = 1, binding = 2) SSBO_QUALIFIER buffer blockDataBuffer"), r.source());
        assertFalse(r.source().contains("GL_ARB_shader_storage_buffer_object"), r.source());
        String full = IncludeExpander.expand(PackCompiler.withDefines(r.source(), "#define MULTIDRAW_TERRAIN\n"), VanillaStandIns.INCLUDES);
        assertEquals(java.util.Optional.empty(), validator.validate(full, Stage.VERTEX, "shadow"));
    }

    @Test
    void aReadonlyBufferInAFragmentStageValidates() throws Exception {
        String fragment = """
            #version 120
            layout(std430, binding = 0) readonly buffer blockDataBuffer { uvec4 data[]; } blockDataSSBO;
            void main() { gl_FragColor = vec4(blockDataSSBO.data[0]); }
            """;
        GlslRewriter.Result r = GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), WITH_BUFFER);
        assertTrue(r.source().contains("layout(std430, set = 1, binding = 2) readonly buffer blockDataBuffer"), r.source());
        assertEquals(java.util.Optional.empty(), validator.validate(r.source(), Stage.FRAGMENT, "composite"));
    }

    @Test
    void aBufferWithoutItsBufferObjectIsRefused() {
        String fragment = """
            #version 430
            layout(std430, binding = 3) buffer playerVerticesBuffer { vec3 p[216]; };
            void main() { gl_FragColor = vec4(p[0], 1.0); }
            """;
        PackException e = assertThrows(PackException.class,
            () -> GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), WITH_BUFFER));
        assertTrue(e.getMessage().contains("playerVerticesBuffer") && e.getMessage().contains("bufferObject.3"), e.getMessage());
    }

    @Test
    void aStorageBufferIsRefusedByName() {
        String fragment = """
            #version 430
            layout(std430, binding = 0) readonly buffer blockDataBuffer {
                uint data[];
            };
            void main() { gl_FragColor = vec4(float(data[0])); }
            """;
        PackException e = assertThrows(PackException.class,
            () -> GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), images));
        assertTrue(e.getMessage().contains("storage buffer blockDataBuffer"), e.getMessage());
    }

    @Test
    void anImageThePackDidNotDeclareIsStillRefused() {
        String fragment = "#version 120\nuniform usampler3D other;\nvoid main() { gl_FragColor = vec4(texelFetch(other, ivec3(0), 0)); }\n";
        PackException e = assertThrows(PackException.class,
            () -> GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), images));
        assertTrue(e.getMessage().contains("usampler3D"), e.getMessage());
    }

    @Test
    void theCompilerHandsThePacksImagesToEveryProgram(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        ShadowCompileTest.write(tmp, "shaders/shaders.properties",
            "image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8\n");
        ShadowCompileTest.write(tmp, "shaders/shadow.vsh", SHADOW_VERTEX);
        ShadowCompileTest.write(tmp, "shaders/shadow.fsh", "#version 120\nvoid main() { gl_FragData[0] = vec4(1.0); }\n");
        ShadowCompileTest.write(tmp, "shaders/final.fsh", """
            #version 120
            uniform usampler3D voxel_sampler;
            uniform sampler2D colortex0;
            varying vec2 texcoord;
            void main() { gl_FragColor = texture2D(colortex0, texcoord) * float(texelFetch(voxel_sampler, ivec3(0), 0).r); }
            """);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of(), Map.of(IrisFeatures.CUSTOM_IMAGES, "")));
            PackCompiler.CompiledPack compiled = PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES);
            assertNull(compiled.shadowError());
            assertTrue(compiled.shadowProgram().vertexSource().contains("layout(set = 1, binding = 0, r16ui)"));
            assertEquals(java.util.List.of("colortex0"), compiled.programs().get(0).samplers());
        }
    }
}
