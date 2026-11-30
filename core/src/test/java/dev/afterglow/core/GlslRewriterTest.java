package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Result;
import dev.afterglow.core.GlslRewriter.Stage;
import java.util.List;
import org.junit.jupiter.api.Test;

class GlslRewriterTest {
    static Result frag(String src) throws PackException {
        return GlslRewriter.rewrite(src, Stage.FRAGMENT, 2);
    }

    /** The rewritten source after the generated header. */
    static String body(Result r) {
        return r.source().substring(r.source().indexOf("#line 1\n") + "#line 1\n".length());
    }

    @Test
    void lexerRoundTrips() {
        String src = "#version 120\nuniform float x; // c\n/* b */ void main() { a = 1.0e-3 + .5; }\n#define A \\\n 1\n";
        assertEquals(src, GlslLexer.join(GlslLexer.lex(src)));
    }

    @Test
    void lexerKeepsMultiLineDirectivesTogether() {
        List<GlslLexer.Token> tokens = GlslLexer.lex("#define A \\\n 1\nx");
        assertEquals(GlslLexer.Kind.DIRECTIVE, tokens.get(0).kind());
        assertEquals("#define A \\\n 1", tokens.get(0).text());
    }

    @Test
    void versionIsRaisedTo330AndKeptWhenHigher() throws Exception {
        assertTrue(frag("#version 120\nvoid main() {}").source().startsWith("#version 330\n"));
        assertTrue(frag("#version 450 compatibility\nvoid main() {}").source().startsWith("#version 450\n"));
        assertTrue(frag("void main() {}").source().startsWith("#version 330\n"));
    }

    @Test
    void extensionsMoveToTheHeader() throws Exception {
        Result r = frag("#version 120\n#extension GL_ARB_shader_texture_lod : enable\nvoid main() {}");
        assertTrue(r.source().startsWith("#version 330\n#extension GL_ARB_separate_shader_objects : require\n"
            + "#extension GL_ARB_shader_texture_lod : enable\n"));
        assertFalse(body(r).contains("#extension"));
    }

    @Test
    void knownUniformsMoveIntoTheBlock() throws Exception {
        Result r = frag("#version 120\nuniform float viewWidth;\nvoid main() { float w = viewWidth; }");
        assertTrue(r.usesUniformBlock());
        assertTrue(r.source().contains("layout(std140) uniform AfterglowUniforms {"));
        assertTrue(r.source().contains("#define viewWidth afterglow_u_viewWidth\n"));
        assertFalse(body(r).contains("uniform float viewWidth"));
        assertTrue(r.unknownUniforms().isEmpty());
    }

    @Test
    void aDeclaredButUnusedUniformDoesNotPullInTheBlock() throws Exception {
        Result r = frag("uniform float viewWidth;\nvoid main() {}");
        assertFalse(r.usesUniformBlock());
        assertFalse(r.source().contains("AfterglowUniforms"));
    }

    @Test
    void unknownUniformsBecomeZeroedGlobals() throws Exception {
        Result r = frag("uniform vec3 shadowLightColor;\nuniform float centerDepthSmooth;\nvoid main() {}");
        assertEquals(List.of("shadowLightColor", "centerDepthSmooth"), r.unknownUniforms());
        assertTrue(body(r).contains("vec3 shadowLightColor = vec3(0);"));
        assertTrue(body(r).contains("float centerDepthSmooth = float(0);"));
        assertFalse(body(r).contains("uniform"));
    }

    @Test
    void uniformFormsWithQualifiersListsAndInitialisers() throws Exception {
        Result r = frag("uniform highp float near, far;\nuniform int isEyeInWater = 0;\n"
            + "#ifdef X\nuniform mat4 gbufferProjection;\n#endif\n"
            + "void main() { float d = near + far + float(isEyeInWater) + gbufferProjection[0][0]; }");
        assertFalse(body(r).contains("uniform"));
        assertTrue(r.source().contains("#define near afterglow_u_near\n"));
        assertTrue(r.source().contains("#define far afterglow_u_far\n"));
        assertTrue(r.source().contains("#define isEyeInWater afterglow_u_isEyeInWater\n"));
        assertTrue(r.source().contains("#define gbufferProjection afterglow_u_gbufferProjection\n"));
        assertTrue(body(r).contains("#ifdef X"));
    }

    @Test
    void unknownArrayUniformKeepsItsSizeAndHasNoInitialiser() throws Exception {
        Result r = frag("uniform vec3 lights[4];\nvoid main() {}");
        assertTrue(body(r).contains("vec3 lights[4];"));
    }

    @Test
    void uniformsInsideFunctionsAreNotTouched() throws Exception {
        // not valid GLSL, but proves only global scope is rewritten
        Result r = frag("void main() { int uniform_count; }");
        assertTrue(body(r).contains("int uniform_count;"));
    }

    @Test
    void uniformBlocksAreLeftAlone() throws Exception {
        Result r = frag("uniform Stuff { float a; };\nvoid main() {}");
        assertTrue(body(r).contains("uniform Stuff { float a; };"));
    }

    @Test
    void referencedSamplersAreReportedAndUnusedOnesRemoved() throws Exception {
        Result r = frag("uniform sampler2D colortex0;\nuniform sampler2D colortex5;\nuniform sampler2D depthtex0;\n"
            + "void main() { vec4 c = texture2D(colortex0, vec2(0.5)) + texture2D(depthtex0, vec2(0.5)); }");
        assertEquals(List.of("colortex0", "depthtex0"), r.samplers());
        assertTrue(body(r).contains("uniform sampler2D colortex0;"));
        assertFalse(body(r).contains("colortex5"));
    }

    @Test
    void legacyTextureFunctionsAreRenamed() throws Exception {
        Result r = frag("uniform sampler2D colortex0;\nvoid main() { texture2D(colortex0, vec2(0)); texture2DLod(colortex0, vec2(0), 1.0); }");
        assertTrue(body(r).contains("texture(colortex0, vec2(0));"));
        assertTrue(body(r).contains("textureLod(colortex0, vec2(0), 1.0);"));
    }

    @Test
    void fragDataBecomesDeclaredOutputs() throws Exception {
        Result r = frag("void main() { gl_FragData[0] = vec4(1); gl_FragData [ 1 ] = vec4(0); }");
        assertTrue(r.source().contains("layout(location = 0) out vec4 afterglow_out0;\n"));
        assertTrue(r.source().contains("layout(location = 1) out vec4 afterglow_out1;\n"));
        assertTrue(body(r).contains("afterglow_out0 = vec4(1); afterglow_out1 = vec4(0);"));
    }

    @Test
    void fragColorIsOutputZero() throws Exception {
        Result r = frag("void main() { gl_FragColor = vec4(1); }");
        assertTrue(r.source().contains("layout(location = 0) out vec4 afterglow_out0;\n"));
        assertTrue(body(r).contains("afterglow_out0 = vec4(1);"));
    }

    @Test
    void outputsBeyondTheDrawBuffersBecomePlainGlobals() throws Exception {
        Result r = frag("void main() { gl_FragData[3] = vec4(1); }");
        assertTrue(r.source().contains("\nvec4 afterglow_out3;\n"));
        assertFalse(r.source().contains("location = 3"));
    }

    @Test
    void nonConstantFragDataIndexIsAnError() {
        assertThrows(PackException.class, () -> frag("void main() { int i = 0; gl_FragData[i] = vec4(1); }"));
    }

    @Test
    void macrosAreRewrittenToo() throws Exception {
        Result r = frag("uniform sampler2D colortex0;\n#define SAMPLE(uv) texture2D(colortex0, uv)\n"
            + "#define OUT gl_FragData[1]\nvoid main() { OUT = SAMPLE(vec2(0)); }");
        assertTrue(body(r).contains("#define SAMPLE(uv) texture(colortex0, uv)"));
        assertTrue(body(r).contains("#define OUT afterglow_out1"));
        assertTrue(r.source().contains("layout(location = 1) out vec4 afterglow_out1;\n"));
        assertEquals(List.of("colortex0"), r.samplers());
    }

    @Test
    void varyingBecomesInOrOut() throws Exception {
        assertTrue(body(frag("varying vec2 texcoord;\nvoid main() {}")).contains("in vec2 texcoord;"));
        Result v = GlslRewriter.rewrite("varying vec2 texcoord;\nvoid main() {}", Stage.VERTEX, 0);
        assertTrue(body(v).contains(" out vec2 texcoord;"));
    }

    @Test
    void vertexBuiltInsAreReplaced() throws Exception {
        Result v = GlslRewriter.rewrite(
            "varying vec2 texcoord;\nvoid main() { gl_Position = ftransform(); texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy; }",
            Stage.VERTEX, 0);
        assertTrue(body(v).contains("gl_Position = afterglow_ftransform();"));
        assertTrue(body(v).contains("(afterglow_TextureMatrix[0] * afterglow_MultiTexCoord0).xy"));
        assertTrue(v.source().contains("#define afterglow_ftransform()"));
    }

    @Test
    void lineNumbersArePreserved() throws Exception {
        String src = "#version 120\nuniform float\n  viewWidth;\n#extension GL_X : enable\nvoid main() { BAD; }";
        Result r = frag(src);
        String[] lines = body(r).split("\n", -1);
        assertTrue(lines[4].contains("BAD"), "line 5 should still hold the statement, got: " + lines[4]);
    }

    @Test
    void defaultVertexIsSelfContained() {
        assertTrue(GlslRewriter.DEFAULT_VERTEX.startsWith("#version 330\n"));
        assertTrue(GlslRewriter.DEFAULT_VERTEX.contains("layout(location = 0) out vec2 texcoord;"));
        assertEquals(0, GlslRewriter.DEFAULT_VARYINGS.locations().get("texcoord"));
    }

    // Minecraft 26.3 compiles every shader as Vulkan GLSL: stage inputs and outputs need explicit locations.

    @Test
    void varyingsGetExplicitLocationsInDeclarationOrder() throws Exception {
        Result v = GlslRewriter.rewrite("varying vec2 a;\nvarying vec3 b;\nvoid main() {}", Stage.VERTEX, 0);
        assertTrue(body(v).contains("layout(location = 0) out vec2 a;"), body(v));
        assertTrue(body(v).contains("layout(location = 1) out vec3 b;"), body(v));
    }

    @Test
    void fragmentVaryingsTakeTheVertexStageLocations() throws Exception {
        Result v = GlslRewriter.rewrite("varying vec2 a;\nvarying vec3 b;\nvoid main() {}", Stage.VERTEX, 0);
        Result f = GlslRewriter.rewrite("varying vec3 b;\nvarying vec2 a;\nvarying float extra;\nvoid main() {}",
            Stage.FRAGMENT, 1, v.varyings());
        assertTrue(body(f).contains("layout(location = 1) in vec3 b;"), body(f));
        assertTrue(body(f).contains("layout(location = 0) in vec2 a;"), body(f));
        assertTrue(body(f).contains("layout(location = 2) in float extra;"), body(f));
    }

    @Test
    void aMacroStandingForInOrOutDeclaresVaryings() throws Exception {
        // I Like Vanilla: `#define in_out out` in the vertex stage, `in` in the fragment stage.
        Result v = GlslRewriter.rewrite("#define in_out out\nin_out vec2 texcoord;\nvoid main() { texcoord = vec2(0.0); }",
            Stage.VERTEX, 0);
        assertTrue(body(v).contains("layout(location = 0) out vec2 texcoord;"), body(v));
        assertFalse(body(v).contains("#define in_out"), body(v));
        Result f = GlslRewriter.rewrite("#define in_out in\nin_out vec2 texcoord;\nvoid main() { gl_FragColor = vec4(texcoord, 0.0, 1.0); }",
            Stage.FRAGMENT, 1, v.varyings());
        assertTrue(body(f).contains("layout(location = 0) in vec2 texcoord;"), body(f));
        Result undefined = GlslRewriter.rewrite("#define Q out\n#undef Q\nfloat Q;\nvoid main() {}", Stage.VERTEX, 0);
        assertTrue(body(undefined).contains("float Q;"), body(undefined));
    }

    @Test
    void aFullScreenProgramsOwnVertexInputReadsAsZero() throws Exception {
        // RedHat's composite1 declares the terrain attribute mc_Entity, which a full-screen quad has no data for.
        Result v = GlslRewriter.rewrite("attribute vec4 mc_Entity;\nvarying vec2 uv;\nvoid main() { uv = mc_Entity.xy; }",
            Stage.VERTEX, 0);
        assertTrue(body(v).contains("vec4 mc_Entity = vec4(0);"), body(v));
        assertFalse(body(v).contains("in vec4 mc_Entity"), body(v));
    }

    @Test
    void aFullScreenProgramsVariableNamedTextureDoesNotHideTheFunction() throws Exception {
        // I Like Vanilla and Bloop declare `uniform sampler2D texture;` in every program.
        Result f = GlslRewriter.rewrite("uniform sampler2D texture;\nuniform sampler2D colortex0;\n"
            + "vec4 get(sampler2D texture, vec2 uv) { return texture2D(texture, uv); }\n"
            + "void main() { gl_FragColor = get(colortex0, vec2(0.5)) + texture2D(texture, vec2(0.5)); }\n",
            Stage.FRAGMENT, 1);
        assertFalse(java.util.regex.Pattern.compile("\\btexture\\b(?!\\s*\\()").matcher(body(f)).find(), body(f));
        assertTrue(body(f).contains("texture(afterglow_pack_texture, uv)"), body(f));
    }

    @Test
    void overloadsForBothSamplerKindsStayApart() throws Exception {
        // BSL Classic: texture2DShadow(sampler2D, vec3) filters by hand, texture2DShadow(sampler2DShadow, vec3) compares.
        Result f = GlslRewriter.rewrite("uniform sampler2DShadow shadowtex0;\nuniform sampler2D shadowcolor0;\n"
            + "float texture2DShadow(sampler2D s, vec3 p) { return texture2D(s, p.xy).x; }\n"
            + "float texture2DShadow(sampler2DShadow s, vec3 p) { return shadow2D(s, p).x; }\n"
            + "void main() { gl_FragColor = vec4(texture2DShadow(shadowtex0, vec3(0.5)), texture2DShadow(shadowcolor0, vec3(0.5)), 0.0, 1.0); }\n",
            Stage.FRAGMENT, 1);
        String b = body(f);
        assertTrue(b.contains("float texture2DShadow(sampler2D s, vec3 p)"), b);
        assertTrue(b.contains("float texture2DShadow_afterglowCompare(sampler2D s, vec3 p)"), b);
        assertTrue(b.contains("texture2DShadow_afterglowCompare(shadowtex0, vec3(0.5))"), b);
        assertTrue(b.contains("texture2DShadow(shadowcolor0, vec3(0.5))"), b);
    }

    @Test
    void aStructVaryingTakesALocationPerMember() throws Exception {
        // Photon: `flat in CloudsParameters clouds_params;` followed by more varyings.
        String structs = "struct Inner { vec3 a; mat3 m; };\nstruct Params { float x, y; Inner inner; vec2 v[2]; };\n";
        Result v = GlslRewriter.rewrite(structs + "flat out Params p;\nout vec2 uv;\nvoid main() {}", Stage.VERTEX, 0);
        assertTrue(body(v).contains("layout(location = 0) flat out Params p;"), body(v));
        // 2 floats + (1 + 3) + 2 = 8
        assertTrue(body(v).contains("layout(location = 8) out vec2 uv;"), body(v));
    }

    @Test
    void anArraySizeOnTheTypeTakesItsLocations() throws Exception {
        // Noble: flat in vec3[9] skyIlluminanceCoefficients;
        Result v = GlslRewriter.rewrite("flat out vec3[9] c;\nout vec2 uv;\nvoid main() {}", Stage.VERTEX, 0);
        assertTrue(body(v).contains("layout(location = 0) flat out vec3 c[9];"), body(v));
        assertTrue(body(v).contains("layout(location = 9) out vec2 uv;"), body(v));
    }

    @Test
    void anIntegerColourBufferIsReadThroughAnIntegerSampler() throws Exception {
        Result f = GlslRewriter.rewrite("uniform usampler2D colortex3;\nuniform isampler2D DATA;\n"
            + "void main() { gl_FragColor = vec4(texelFetch(colortex3, ivec2(0), 0)) + vec4(texelFetch(DATA, ivec2(0), 0)); }",
            Stage.FRAGMENT, 1);
        assertTrue(f.samplers().containsAll(List.of("colortex3", "DATA")), f.samplers().toString());
        assertThrows(PackException.class, () -> GlslRewriter.rewrite("uniform usampler2D depthtex0;\n"
            + "void main() { gl_FragColor = vec4(texelFetch(depthtex0, ivec2(0), 0)); }", Stage.FRAGMENT, 1));
    }

    @Test
    void aSamplerDeclaredUnderAMacroIsDeclaredUnderItsName() throws Exception {
        // Shrimple: #define BUFFER_DEFERRED_DATA colortex3, then uniform usampler2D BUFFER_DEFERRED_DATA;
        Result f = GlslRewriter.rewrite("#define BUFFER_DEFERRED_DATA colortex3\nuniform usampler2D BUFFER_DEFERRED_DATA;\n"
            + "void main() { gl_FragColor = vec4(texelFetch(BUFFER_DEFERRED_DATA, ivec2(0), 0)); }", Stage.FRAGMENT, 1);
        assertTrue(f.samplers().contains("colortex3"), f.samplers().toString());
        assertTrue(body(f).contains("uniform usampler2D colortex3;"), body(f));
    }

    @Test
    void anInterfaceBlockTakesALocationMatchedByName() throws Exception {
        // Shrimple: out VertexData { vec4 color; vec2 lmcoord; ... } vOut; / in VertexData { ... } vIn;
        Result v = GlslRewriter.rewrite("out vec2 uv;\nout VertexData {\n vec4 color;\n mat3 m;\n} vOut;\nout float last;\n"
            + "void main() { vOut.color = vec4(1.0); }", Stage.VERTEX, 0);
        assertTrue(body(v).contains("layout(location = 1) /* afterglow block */ out VertexData {"), body(v));
        assertTrue(v.source().contains("#extension GL_ARB_enhanced_layouts : enable"), v.source());
        assertTrue(body(v).contains("layout(location = 5) out float last;"), body(v));
        Result f = GlslRewriter.rewrite("in VertexData {\n vec4 color;\n mat3 m;\n} vIn;\nin vec2 uv;\n"
            + "void main() { gl_FragColor = vIn.color; }", Stage.FRAGMENT, 1, v.varyings());
        assertTrue(body(f).contains("layout(location = 1) /* afterglow block */ in VertexData {"), body(f));
        assertTrue(body(f).contains("layout(location = 0) in vec2 uv;"), body(f));
    }

    @Test
    void commaListsMatricesAndArraysTakeSeparateSlots() throws Exception {
        Result v = GlslRewriter.rewrite("varying mat3 m, n;\nvarying vec2 c[2];\nvarying vec2 d;\nvoid main() {}",
            Stage.VERTEX, 0);
        assertTrue(body(v).contains("layout(location = 0) out mat3 m;"), body(v));
        assertTrue(body(v).contains("layout(location = 3) out mat3 n;"), body(v));
        assertTrue(body(v).contains("layout(location = 6) out vec2 c[2];"), body(v));
        assertTrue(body(v).contains("layout(location = 8) out vec2 d;"), body(v));
    }

    @Test
    void interpolationQualifiersStayAfterTheLayout() throws Exception {
        Result v = GlslRewriter.rewrite("flat varying int id;\nvoid main() {}", Stage.VERTEX, 0);
        assertTrue(body(v).contains("layout(location = 0) flat out int id;"), body(v));
    }

    @Test
    void modernInAndOutDeclarationsGetLocationsToo() throws Exception {
        Result v = GlslRewriter.rewrite("#version 330\nout vec2 uv;\nvoid main() { vec2 t = vec2(0.0); uv = t; }", Stage.VERTEX, 0);
        assertTrue(body(v).contains("layout(location = 0) out vec2 uv;"), body(v));
        Result f = GlslRewriter.rewrite("#version 330\nin vec2 uv;\nvoid f(in vec2 p) {}\nvoid main() {}", Stage.FRAGMENT, 1,
            v.varyings());
        assertTrue(body(f).contains("layout(location = 0) in vec2 uv;"), body(f));
        assertTrue(body(f).contains("void f(in vec2 p) {}"), body(f));
    }

    @Test
    void varyingDeclarationsKeepTheirLineCount() throws Exception {
        Result f = frag("varying vec2\n  a,\n  b;\nvoid main() { BAD; }");
        String[] lines = body(f).split("\n", -1);
        assertTrue(lines[3].contains("BAD"), "line 4 should still hold the statement, got: " + lines[3]);
    }

    @Test
    void vertexIdUsesTheVulkanName() throws Exception {
        Result v = GlslRewriter.rewrite("void main() { int i = gl_VertexID; }", Stage.VERTEX, 0);
        assertTrue(body(v).contains("int i = gl_VertexIndex;"), body(v));
        assertFalse(v.source().contains("gl_VertexID"));
        assertFalse(GlslRewriter.DEFAULT_VERTEX.contains("gl_VertexID"));
    }

    @Test
    void headerEnablesSeparateShaderObjects() throws Exception {
        assertTrue(frag("void main() {}").source().startsWith(
            "#version 330\n#extension GL_ARB_separate_shader_objects : require\n"));
    }

    @Test
    void usedSamplerOfAnUnsupportedTypeIsAPackError() {
        // Only 2D colour and depth textures exist in slice 1; binding one to a shadow or 3D sampler is undefined.
        for (String type : List.of("sampler2DShadow", "sampler3D", "samplerCube")) {
            PackException e = assertThrows(PackException.class,
                () -> frag("uniform " + type + " mystery;\nvoid main() { gl_FragColor = vec4(textureSize(mystery, 0).x); }"));
            assertTrue(e.getMessage().contains(type) && e.getMessage().contains("mystery"), e.getMessage());
        }
    }

    @Test
    void unusedSamplerOfAnUnsupportedTypeIsDropped() throws Exception {
        Result r = frag("uniform sampler2DShadow shadowtex0;\nvoid main() { gl_FragColor = vec4(1.0); }");
        assertEquals(List.of(), r.samplers());
        assertFalse(body(r).contains("shadowtex0"));
    }

    static final String FOGGY = "#version 120\nvoid main() {\n"
        + "  float f = (10.0 - gl_Fog.start) * gl_Fog.scale;\n"
        + "  gl_FragColor = vec4(gl_Fog.color.rgb * f, gl_Fog.density + gl_Fog.end);\n}\n";

    @Test
    void glFogBecomesAStructBuiltFromTheUniformBlock() throws Exception {
        Result r = frag(FOGGY);
        assertTrue(r.usesUniformBlock(), "the fog values live in the block");
        assertFalse(body(r).contains("gl_Fog"));
        assertTrue(body(r).contains("afterglow_Fog.start"));
        assertTrue(r.source().contains("struct afterglow_FogParameters"));
        assertTrue(r.source().contains("afterglow_u_fogStart"));
        assertEquals(FOGGY.split("\n", -1).length, body(r).split("\n", -1).length, "line count is unchanged");
    }

    @Test
    void programsWithoutGlFogGetNoFogCode() throws Exception {
        Result r = frag("#version 120\nvoid main() { gl_FragColor = vec4(1.0); }\n");
        assertFalse(r.source().contains("afterglow_FogParameters"));
        assertFalse(r.usesUniformBlock());
    }

    @Test
    void moreLegacyTextureFunctionsAreRenamed() throws Exception {
        Result r = frag("uniform sampler2D colortex1;\n"
            + "vec4 deep(sampler3D volume, samplerCube sky) { return texture3DLod(volume, vec3(0), 0.0) + textureCubeLod(sky, vec3(1), 0.0); }\n"
            + "void main() { gl_FragData[0] = texelFetch2D(colortex1, ivec2(0), 0) + texture2DOffset(colortex1, vec2(0), ivec2(1))\n"
            + "  + texture2DLodOffset(colortex1, vec2(0), 0.0, ivec2(1)) + texture2DProjLod(colortex1, vec3(0, 0, 1), 0.0); }");
        String body = body(r);
        assertTrue(body.contains("texelFetch(colortex1, ivec2(0), 0)"), body);
        assertTrue(body.contains("textureOffset(colortex1, vec2(0), ivec2(1))"), body);
        assertTrue(body.contains("textureLodOffset(colortex1, vec2(0), 0.0, ivec2(1))"), body);
        assertTrue(body.contains("textureProjLod(colortex1, vec3(0, 0, 1), 0.0)"), body);
        assertTrue(body.contains("textureLod(volume, vec3(0), 0.0)"), body);
        assertTrue(body.contains("textureLod(sky, vec3(1), 0.0)"), body);
    }

    @Test
    void aVariableNamedSamplerIsRenamed() throws Exception {
        // `sampler` is a keyword in the GLSL the game compiles; packs name a sampler parameter that.
        Result r = frag("uniform sampler2D colortex1;\nvec4 read(sampler2D sampler, vec2 c) { return texture2D(sampler, c); }\n"
            + "void main() { gl_FragData[0] = read(colortex1, vec2(0)); }");
        assertTrue(body(r).contains("vec4 read(sampler2D afterglow_sampler, vec2 c) { return texture(afterglow_sampler, c); }"), body(r));
        assertEquals(List.of("colortex1"), r.samplers());
    }

    @Test
    void theFogCoordinatePassesFromVertexToFragment() throws Exception {
        Result v = GlslRewriter.rewrite("varying vec2 uv;\nvoid main() { gl_Position = ftransform(); uv = vec2(0); gl_FogFragCoord = gl_Position.z; }",
            Stage.VERTEX, 0);
        assertTrue(v.source().contains("layout(location = 1) out float afterglow_FogFragCoord;"), v.source());
        assertTrue(body(v).contains("afterglow_FogFragCoord = gl_Position.z;"), body(v));
        Result f = GlslRewriter.rewrite("varying vec2 uv;\nvoid main() { gl_FragData[0] = vec4(gl_FogFragCoord); }",
            Stage.FRAGMENT, 1, v.varyings());
        assertTrue(f.source().contains("layout(location = 1) in float afterglow_FogFragCoord;"), f.source());
        assertTrue(body(f).contains("vec4(afterglow_FogFragCoord)"), body(f));
    }

    @Test
    void theFogCoordinateIsZeroWhenNoVertexStageWritesIt() throws Exception {
        Result f = frag("void main() { gl_FragData[0] = vec4(gl_FogFragCoord); }");
        assertTrue(f.source().contains("float afterglow_FogFragCoord = 0.0;"), f.source());
        assertFalse(f.source().contains("in float afterglow_FogFragCoord"), f.source());
    }

    @Test
    void aPackFunctionNamedLikeANewerBuiltInGetsItsOwnName() throws Exception {
        Result r = frag("float round(float x) { return floor(x + 0.5); }\n"
            + "void main() { gl_FragData[0] = vec4(round(0.4), trunc(1.5), 0, 0); }");
        assertTrue(body(r).contains("float afterglow_pack_round(float x)"), body(r));
        assertTrue(body(r).contains("vec4(afterglow_pack_round(0.4), trunc(1.5), 0, 0)"), "only the one the pack defines: " + body(r));
    }

    @Test
    void aNewerBuiltInThePackOnlyCallsKeepsItsName() throws Exception {
        Result r = frag("void main() { float round = 1.0; gl_FragData[0] = vec4(fma(1.0, 2.0, 3.0)); }");
        assertFalse(body(r).contains("afterglow_pack_"), body(r));
    }

    @Test
    void aNumberDeclaredAsAnotherKindThanTheBlockHoldsIsConverted() throws Exception {
        Result r = frag("uniform int frameTimeCounter;\nuniform float frameCounter;\n"
            + "void main() { gl_FragData[0] = vec4(frameCounter, float(frameTimeCounter), 0, 0); }");
        assertTrue(r.usesUniformBlock());
        assertTrue(body(r).contains("int frameTimeCounter = int(afterglow_u_frameTimeCounter);"), body(r));
        assertTrue(body(r).contains("float frameCounter = float(afterglow_u_frameCounter);"), body(r));
        assertFalse(r.source().contains("#define frameCounter"), "no macro for a converted uniform");
        assertTrue(r.unknownUniforms().isEmpty());
    }

    @Test
    void aUniformThePackAlsoDefinesIsReadThroughAGlobal() throws Exception {
        // Our own `#define viewWidth afterglow_u_viewWidth` would be defined a second time by the pack's.
        Result r = frag("uniform float viewWidth;\n#define viewWidth 640.0\nvoid main() { gl_FragData[0] = vec4(viewWidth); }");
        assertTrue(body(r).contains("float viewWidth = float(afterglow_u_viewWidth);"), body(r));
        assertFalse(r.source().contains("#define viewWidth afterglow_u_viewWidth"), r.source());
        assertTrue(body(r).contains("#define viewWidth 640.0"), body(r));
    }

    @Test
    void samplerNamesInACommentAfterADirectiveAreNotUses() throws Exception {
        Result r = frag("uniform sampler2D colortex1;\nuniform sampler2D shadowtex0;\n"
            + "#define SHADOW_MODE 1 // [0 1] shadowtex0 or colortex1\n"
            + "#define OTHER 2 /* colortex1 */\nvoid main() { gl_FragData[0] = vec4(SHADOW_MODE + OTHER); }");
        assertTrue(r.samplers().isEmpty(), r.samplers().toString());
        assertFalse(body(r).contains("uniform sampler2D"), body(r));
    }

    @Test
    void aSamplerNamedInADirectiveItselfIsStillAUse() throws Exception {
        Result r = frag("uniform sampler2D colortex1;\n#define READ(c) texture2D(colortex1, c) // the colour\n"
            + "void main() { gl_FragData[0] = READ(vec2(0)); }");
        assertEquals(List.of("colortex1"), r.samplers());
    }

    @Test
    void gatherOnAComparisonSampler() throws Exception {
        Result r = frag("#version 400\nuniform sampler2DShadow shadowtex0;\n"
            + "void main() { gl_FragData[0] = textureGather(shadowtex0, vec2(0.5), 0.5); }");
        assertTrue(body(r).contains("uniform sampler2D shadowtex0;"), body(r));
        assertTrue(body(r).contains("afterglow_shadowGather(shadowtex0, vec2(0.5), 0.5)"), body(r));
        assertTrue(r.source().contains("vec4 afterglow_shadowGather(sampler2D s, vec2 c, float ref)"), r.source());
    }
}
