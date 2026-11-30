package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Result;
import dev.afterglow.core.GlslRewriter.Stage;
import dev.afterglow.core.GlslRewriter.Varyings;
import java.util.List;
import org.junit.jupiter.api.Test;

class GbufferRewriteTest {
    static final VertexLayout TERRAIN = VertexLayout.of(DrawKind.TERRAIN);
    static final VertexLayout ENTITY = VertexLayout.of(DrawKind.ENTITY);

    static Result vert(VertexLayout layout, String src) throws PackException {
        return GlslRewriter.rewriteGbuffer(src, Stage.VERTEX, layout, new int[0], Varyings.NONE);
    }

    static Result frag(String src, int... outputLocations) throws PackException {
        return GlslRewriter.rewriteGbuffer(src, Stage.FRAGMENT, TERRAIN, outputLocations, Varyings.NONE);
    }

    static String body(Result r) {
        return r.source().substring(r.source().indexOf("#line 1\n") + "#line 1\n".length());
    }

    @Test
    void aMacroNamingALegacySamplerReadsTheTextureBeingDrawn() throws Exception {
        // I Like Vanilla: uniform sampler2D tex; #define MAIN_TEXTURE tex
        Result r = frag("uniform sampler2D texture;\nuniform sampler2D tex;\n#define MAIN_TEXTURE tex\n#define tex2 tex\n"
            + "void main() { gl_FragData[0] = texture2D(MAIN_TEXTURE, vec2(0.5)); }");
        assertTrue(r.source().contains("#define MAIN_TEXTURE Sampler0"), r.source());
        assertTrue(r.source().contains("#define tex2 Sampler0"), r.source());
    }

    @Test
    void terrainVertexReadsVanillaAttributesAndBlocks() throws Exception {
        Result r = vert(TERRAIN, "void main() { gl_Position = ftransform(); }");
        String s = r.source();
        assertTrue(s.contains("#include <minecraft:terrainglobals.glsl>"));
        assertTrue(s.contains("layout(location = 0) in vec3 Position;"));
        assertTrue(s.contains("layout(location = 3) in ivec2 UV2;"));
        assertTrue(s.contains("#ifdef MULTIDRAW_TERRAIN"));
        assertTrue(s.contains("ChunkPosition - CameraBlockPos"));
        assertTrue(body(r).contains("gl_Position = afterglow_ftransform();"));
    }

    @Test
    void entityVertexHasARealNormalAndTerrainAConstantOne() throws Exception {
        String src = "varying vec3 n;\nvoid main() { n = gl_NormalMatrix * gl_Normal; gl_Position = ftransform(); }";
        Result e = vert(ENTITY, src);
        assertTrue(e.source().contains("layout(location = 5) in vec3 Normal;"));
        assertTrue(e.source().contains("#define afterglow_Normal Normal"));
        assertTrue(body(e).contains("n = afterglow_NormalMatrix * afterglow_Normal;"));
        Result t = vert(TERRAIN, src);
        assertTrue(t.source().contains("#define afterglow_Normal vec3(0.0, 1.0, 0.0)"));
        assertFalse(t.source().contains(" in vec3 Normal;"));
    }

    @Test
    void legacyMatricesAndTexCoordsAreMapped() throws Exception {
        Result r = vert(TERRAIN, "varying vec2 uv; varying vec2 lm;\nvoid main() {\n"
            + "uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;\nlm = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;\n"
            + "gl_Position = gl_ProjectionMatrix * gl_ModelViewMatrix * gl_Vertex; vec4 c = gl_Color; }");
        String b = body(r);
        assertTrue(b.contains("afterglow_TextureMatrix[0] * afterglow_MultiTexCoord0"));
        assertTrue(b.contains("afterglow_TextureMatrix[1] * afterglow_MultiTexCoord1"));
        assertTrue(b.contains("afterglow_Projection * afterglow_ModelView * afterglow_Vertex"));
        assertTrue(b.contains("vec4 c = afterglow_Color;"));
        assertTrue(r.source().contains("#define afterglow_ModelView (afterglow_u_afterglowViewBob * ModelViewMat)"));
        assertTrue(r.source().contains("#define afterglow_Projection (ProjMat * afterglow_u_afterglowViewBobInverse)"));
        assertTrue(r.usesUniformBlock(), "the view bobbing is read from the uniform block");
    }

    @Test
    void viewBobbingIsMovedOnlyWhereTheLevelsProjectionIsUsed() throws Exception {
        String source = "void main() { gl_Position = gl_ProjectionMatrix * (gl_ModelViewMatrix * gl_Vertex); }";
        for (VertexLayout plain : new VertexLayout[] {VertexLayout.of(DrawKind.HAND), VertexLayout.shadow(), VertexLayout.shadowQuadFetch()}) {
            Result r = vert(plain, source);
            assertTrue(r.source().contains("#define afterglow_ModelView ModelViewMat"), r.source());
            assertTrue(r.source().contains("#define afterglow_Projection ProjMat"), r.source());
            assertFalse(r.usesUniformBlock());
        }
        for (DrawKind kind : DrawKind.values()) {
            if (kind != DrawKind.HAND) {
                Result r = vert(VertexLayout.of(kind), source);
                assertTrue(r.source().contains("afterglow_u_afterglowViewBob * ModelViewMat"), kind + ": " + r.source());
                assertTrue(r.usesUniformBlock(), kind.toString());
            }
        }
        assertFalse(vert(TERRAIN, "void main() { gl_Position = ftransform(); }").usesUniformBlock(),
            "ftransform needs neither matrix on its own");
    }

    @Test
    void attributesVanillaHasNoDataForReadAsZero() throws Exception {
        Result r = vert(TERRAIN, "attribute vec4 mc_Entity;\nattribute vec4 at_tangent, mc_midTexCoord;\n"
            + "void main() { float id = mc_Entity.x; gl_Position = ftransform(); }");
        String b = body(r);
        assertTrue(r.source().contains("vec4 mc_Entity;"), r.source());
        assertTrue(b.contains("vec4 at_tangent = vec4(1.0, 0.0, 0.0, 1.0);"), b);
        assertTrue(b.contains("vec4 mc_midTexCoord = vec4(0);"), b);
        assertFalse(b.contains("in vec4 mc_Entity"));
        assertTrue(b.split("\n", -1)[2].contains("void afterglow_main()"), "line count must be preserved");
    }

    @Test
    void packSamplersAreRenamedToVanillaOnes() throws Exception {
        Result r = frag("uniform sampler2D texture;\nuniform sampler2D lightmap;\nvarying vec2 uv;\n"
            + "void main() { gl_FragData[0] = texture2D(texture, uv) * texture2D(lightmap, uv); }", 0);
        String b = body(r);
        assertTrue(b.contains("uniform sampler2D Sampler0;"), b);
        assertTrue(b.contains("uniform sampler2D Sampler2;"), b);
        assertTrue(b.contains("afterglow_sampleAtlas( uv) * texture(Sampler2, uv)"), b);
        assertEquals(List.of("Sampler0", "Sampler2"), r.samplers());
    }

    @Test
    void gtextureAndTexAreAlsoTheBlockAtlas() throws Exception {
        assertTrue(body(frag("uniform sampler2D gtexture;\nvoid main() { gl_FragData[0] = texture2D(gtexture, vec2(0.0)); }", 0))
            .contains("afterglow_sampleAtlas( vec2(0.0))"));
        assertTrue(body(frag("uniform sampler2D tex;\nvoid main() { gl_FragData[0] = texture2D(tex, vec2(0.0)); }", 0))
            .contains("afterglow_sampleAtlas( vec2(0.0))"));
    }

    @Test
    void outputsGoToTheirAttachmentSlots() throws Exception {
        // DRAWBUFFERS:02 with attachments {0,1,2}: gl_FragData[0] -> slot 0, gl_FragData[1] -> slot 2.
        Result r = frag("void main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(0.5); }", 0, 2);
        assertTrue(r.source().contains("layout(location = 0) out vec4 afterglow_out0;\n"));
        assertTrue(r.source().contains("layout(location = 2) out vec4 afterglow_out1;\n"));
    }

    @Test
    void outputPastTheDeclaredBuffersIsAPlainVariable() throws Exception {
        Result r = frag("void main() { gl_FragData[0] = vec4(1.0); gl_FragData[3] = vec4(0.5); }", 0);
        assertTrue(r.source().contains("\nvec4 afterglow_out3;\n"));
    }

    @Test
    void fragmentMainIsWrappedWithVanillaAlphaCutout() throws Exception {
        Result r = frag("void main() { gl_FragData[0] = vec4(1.0); }", 0);
        assertTrue(body(r).contains("void afterglow_main() { afterglow_out0 = vec4(1.0); }"), body(r));
        String tail = r.source().substring(r.source().lastIndexOf("void main()"));
        assertTrue(tail.contains("afterglow_main();"));
        assertTrue(tail.contains("#elif defined(ALPHA_CUTOUT)"));
        assertTrue(tail.contains("if (afterglow_out0.a < ALPHA_CUTOUT) discard;"));
    }

    @Test
    void varyingsStillGetMatchingLocations() throws Exception {
        Result v = vert(ENTITY, "varying vec2 uv;\nvarying vec3 n;\nvoid main() { gl_Position = ftransform(); }");
        Result f = GlslRewriter.rewriteGbuffer("varying vec3 n;\nvarying vec2 uv;\nvoid main() { gl_FragData[0] = vec4(n, uv.x); }",
            Stage.FRAGMENT, ENTITY, new int[] {0}, v.varyings());
        assertTrue(body(v).contains("layout(location = 0) out vec2 uv;"));
        assertTrue(body(f).contains("layout(location = 1) in vec3 n;"));
        assertTrue(body(f).contains("layout(location = 0) in vec2 uv;"));
    }

    @Test
    void compositeRewritingIsUnchanged() throws Exception {
        Result r = GlslRewriter.rewrite("uniform sampler2D colortex0;\nvoid main() { gl_FragColor = texture2D(colortex0, vec2(0.0)); }",
            Stage.FRAGMENT, 1);
        assertTrue(body(r).contains("void main()"));
        assertFalse(r.source().contains("afterglow_main"));
        assertEquals(List.of("colortex0"), r.samplers());
    }

    // Vanilla's block atlas uses a linear sampler and a nearest-texel function in the shader; a plain lookup blurs
    // terrain close to the camera.

    @Test
    void terrainAtlasLookupsUseVanillaNearestSampling() throws Exception {
        Result r = frag("uniform sampler2D texture;\nvarying vec2 uv;\nvoid main() {\n  gl_FragData[0] = texture2D(\n    texture, uv);\n  BAD;\n}", 0);
        String b = body(r);
        assertTrue(b.contains("afterglow_sampleAtlas("), b);
        assertFalse(b.contains("texture(Sampler0"), b);
        assertTrue(b.contains("uniform sampler2D Sampler0;"), "the atlas sampler must stay declared: " + b);
        assertEquals(List.of("Sampler0"), r.samplers());
        assertTrue(r.source().contains("#include <minecraft:texture_sampling.glsl>"));
        assertTrue(r.source().contains("sampleNearest(Sampler0, uv, 1.0 / vec2(TextureSize))"));
        assertTrue(b.split("\n", -1)[5].contains("BAD"), "line count must be preserved");
    }

    @Test
    void entityTextureLookupsStayPlain() throws Exception {
        Result r = GlslRewriter.rewriteGbuffer("uniform sampler2D texture;\nvarying vec2 uv;\nvoid main() { gl_FragData[0] = texture2D(texture, uv); }",
            Stage.FRAGMENT, ENTITY, new int[] {0}, Varyings.NONE);
        assertTrue(body(r).contains("texture(Sampler0, uv)"), body(r));
        assertFalse(r.source().contains("afterglow_sampleAtlas"));
    }

    @Test
    void terrainProgramThatNeverSamplesTheAtlasGetsNoHelper() throws Exception {
        Result r = frag("void main() { gl_FragData[0] = vec4(1.0); }", 0);
        assertFalse(r.source().contains("sampleNearest(Sampler0"));
    }

    // The legacy sampler names are ordinary words; only a declared sampler uniform may be renamed.

    @Test
    void aLocalVariableNamedLikeALegacySamplerIsLeftAlone() throws Exception {
        Result r = frag("uniform sampler2D texture;\nvarying vec2 uv;\nvoid main() {\n"
            + "  vec4 tex = texture2D(texture, uv);\n  float lightmap = tex.a;\n  gl_FragData[0] = tex * lightmap * texture2D(texture, uv);\n}", 0);
        String b = body(r);
        assertTrue(b.contains("vec4 tex = afterglow_sampleAtlas( uv);"), b);
        assertTrue(b.contains("float lightmap = tex.a;"), b);
        assertTrue(b.contains("afterglow_out0 = tex * lightmap * afterglow_sampleAtlas( uv);"), b);
        assertEquals(List.of("Sampler0"), r.samplers());
    }

    @Test
    void samplersDeclaredInACommaListAreAllRenamed() throws Exception {
        Result r = GlslRewriter.rewriteGbuffer(
            "uniform sampler2D tex, lightmap;\nvarying vec2 uv;\nvoid main() { gl_FragData[0] = texture2D(tex, uv) * texture2D(lightmap, uv); }",
            Stage.FRAGMENT, ENTITY, new int[] {0}, Varyings.NONE);
        assertTrue(body(r).contains("texture(Sampler0, uv) * texture(Sampler2, uv)"), body(r));
    }

    @Test
    void aFragmentStagesOwnOutputsGoToThePassesAttachments() throws Exception {
        // Draw buffer place 1 is attachment 2 here; `colour` has no location and takes the lowest free place, 0;
        // `spare` would be place 2, which the program does not draw to.
        Result r = frag("layout(location = 1) out vec4 data;\nout vec3 colour;\nout vec4 spare;\n"
            + "void main() { colour = vec3(1); data = vec4(0); spare = vec4(0); }", 0, 2);
        assertTrue(body(r).contains("layout(location = 2) out vec4 data;"), body(r));
        assertTrue(body(r).contains("layout(location = 0) out vec3 colour;"), body(r));
        assertTrue(body(r).contains("\nvec4 spare;"), body(r));
        assertFalse(r.source().contains("out vec4 afterglow_out0"), "the pack's own first output stands: " + r.source());
        assertTrue(body(r).contains("#define afterglow_out0 vec4(colour, 1.0)"), "the alpha test reads it: " + body(r));
    }

    @Test
    void anOwnFirstOutputOfFourChannelsIsTheAlphaTestsColour() throws Exception {
        Result r = frag("out vec4 colour;\nvoid main() { colour = vec4(1); }", 0);
        assertTrue(body(r).contains("layout(location = 0) out vec4 colour;"), body(r));
        assertTrue(body(r).contains("#define afterglow_out0 colour"), body(r));
    }

    @Test
    void anOwnFirstOutputThatIsNoColourSwitchesTheAlphaTestOff() throws Exception {
        Result r = frag("out float depth;\nvoid main() { depth = 1.0; }", 0);
        assertTrue(body(r).contains("#define AFTERGLOW_NO_ALPHA_TEST"), body(r));
    }

    @Test
    void ownOutputsKeepTheLineNumbersAfterThem() throws Exception {
        Result r = frag("layout(location = 0)\n  out vec4 colour;\nvoid main() { colour = vec4(1); }", 0);
        String body = body(r);
        assertEquals(2, body.substring(0, body.indexOf("void afterglow_main")).chars().filter(c -> c == '\n').count(), body);
    }

    @Test
    void packVariablesNamedLikeTheGamesVertexInputsMoveAside() throws Exception {
        Result v = vert(TERRAIN, "varying vec4 Color;\nvarying vec3 Normal;\n"
            + "void main() { gl_Position = ftransform(); Color = gl_Color; Normal = gl_Normal; }");
        assertTrue(v.source().contains("layout(location = 1) in vec4 Color;"), "the game's own input keeps its name: " + v.source());
        assertTrue(body(v).contains("layout(location = 0) out vec4 afterglow_pack_Color;"), body(v));
        assertTrue(body(v).contains("afterglow_pack_Color = afterglow_Color; afterglow_pack_Normal = afterglow_Normal;"), body(v));
        Result f = GlslRewriter.rewriteGbuffer("varying vec4 Color;\nvarying vec3 Normal;\nvoid main() { gl_FragData[0] = Color + vec4(Normal, 0); }",
            Stage.FRAGMENT, TERRAIN, new int[] {0}, v.varyings());
        assertTrue(body(f).contains("layout(location = 0) in vec4 afterglow_pack_Color;"), body(f));
        assertTrue(body(f).contains("layout(location = 1) in vec3 afterglow_pack_Normal;"), body(f));
    }

    @Test
    void severalNamesForTheDrawnTextureAreOneSampler() throws Exception {
        Result r = frag("uniform sampler2D tex;\nuniform sampler2D gcolor;\nuniform sampler2D colortex0;\n"
            + "void main() { gl_FragData[0] = texture2D(tex, vec2(0)) + texture2D(gcolor, vec2(0)) + texture2D(colortex0, vec2(0)); }", 0);
        assertEquals(List.of("Sampler0"), r.samplers());
        String body = body(r);
        assertEquals(body.indexOf("uniform sampler2D Sampler0;"), body.lastIndexOf("uniform sampler2D Sampler0;"), body);
        assertFalse(body.contains("gcolor") || body.contains("colortex0"), body);
    }
}
