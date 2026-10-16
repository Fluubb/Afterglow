package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Result;
import dev.afterglow.core.GlslRewriter.Stage;
import dev.afterglow.core.GlslRewriter.Varyings;
import org.junit.jupiter.api.Test;

class QuadFetchRewriteTest {
    static final VertexLayout QUAD = VertexLayout.terrainQuadFetch();
    static final VertexLayout FALLBACK = VertexLayout.of(DrawKind.TERRAIN);

    static Result vert(VertexLayout layout, String src) throws PackException {
        return GlslRewriter.rewriteGbuffer(src, Stage.VERTEX, layout, new int[0], Varyings.NONE);
    }

    static String body(Result r) {
        return r.source().substring(r.source().indexOf("#line 1\n") + "#line 1\n".length());
    }

    static final String FULL = "attribute vec4 mc_Entity;\nattribute vec4 at_tangent;\nattribute vec4 mc_midTexCoord;\n"
        + "varying vec3 n;\nvarying vec4 t;\nvarying vec2 mid;\nvarying float id;\n"
        + "void main() {\n  n = gl_NormalMatrix * gl_Normal;\n  t = at_tangent;\n  mid = mc_midTexCoord.xy;\n"
        + "  id = mc_Entity.x;\n  gl_Position = ftransform();\n}\n";

    @Test
    void layoutsReportWhetherTheyFetch() {
        assertTrue(QUAD.quadFetch());
        assertFalse(FALLBACK.quadFetch());
        assertFalse(VertexLayout.of(DrawKind.ENTITY).quadFetch());
        assertEquals("AfterglowQuads", VertexLayout.TEXEL_BUFFER);
    }

    @Test
    void quadFetchProgramDeclaresTheTexelBufferAndComputesWhatItUses() throws Exception {
        Result r = vert(QUAD, FULL);
        String s = r.source();
        assertTrue(r.usesQuadFetch());
        assertTrue(s.contains("uniform samplerBuffer AfterglowQuads;"));
        assertTrue(s.contains("gl_VertexIndex - (gl_VertexIndex & 3)"));
        String wrapper = s.substring(s.lastIndexOf("void main()"));
        assertTrue(wrapper.contains("afterglow_NormalValue = afterglow_quadNormal();"), wrapper);
        assertTrue(wrapper.contains("at_tangent = vec4(afterglow_quadTangent());"), wrapper);
        assertTrue(wrapper.contains("mc_midTexCoord = vec4(afterglow_quadMidUv());"), wrapper);
        assertTrue(wrapper.contains("mc_Entity = vec4(afterglow_entity());"), wrapper);
        assertTrue(wrapper.contains("afterglow_main();"), wrapper);
        assertTrue(wrapper.indexOf("afterglow_main();") > wrapper.indexOf("mc_Entity ="));
    }

    @Test
    void packAttributeDeclarationsBecomePlainGlobalsOfTheSameType() throws Exception {
        Result r = vert(QUAD, FULL);
        String b = body(r);
        String header = r.source().substring(0, r.source().indexOf("#line 1\n"));
        assertTrue(header.contains("vec4 mc_Entity;"), header);
        assertTrue(header.contains("vec4 at_tangent;"), header);
        assertTrue(header.contains("vec4 mc_midTexCoord;"), header);
        assertFalse(b.contains("in vec4 mc_Entity"));
        assertTrue(b.contains("void afterglow_main() {"), b);
        assertTrue(b.split("\n", -1)[7].contains("void afterglow_main()"), "line count must be preserved");
    }

    @Test
    void narrowerDeclaredTypesAreHonoured() throws Exception {
        Result r = vert(QUAD, "attribute vec3 mc_Entity;\nattribute vec2 mc_midTexCoord;\nvarying float id;\nvarying vec2 mid;\n"
            + "void main() { id = mc_Entity.x; mid = mc_midTexCoord; gl_Position = ftransform(); }\n");
        String wrapper = r.source().substring(r.source().lastIndexOf("void main()"));
        assertTrue(wrapper.contains("mc_Entity = vec3(afterglow_entity());"), wrapper);
        assertTrue(wrapper.contains("mc_midTexCoord = vec2(afterglow_quadMidUv());"), wrapper);
    }

    @Test
    void programUsingOnlyTheBlockIdDoesNotFetch() throws Exception {
        Result r = vert(QUAD, "attribute vec4 mc_Entity;\nvarying float id;\nvoid main() { id = mc_Entity.x; gl_Position = ftransform(); }\n");
        assertFalse(r.usesQuadFetch());
        assertFalse(r.source().contains("samplerBuffer"));
        assertFalse(r.source().contains("texelFetch"));
        assertTrue(r.source().contains("mc_Entity = vec4(afterglow_entity());"));
    }

    @Test
    void programUsingNoneOfTheInputsHasNoWrapperWork() throws Exception {
        Result r = vert(QUAD, "void main() { gl_Position = ftransform(); }\n");
        assertFalse(r.usesQuadFetch());
        assertFalse(r.source().contains("samplerBuffer"));
        String wrapper = r.source().substring(r.source().lastIndexOf("void main()"));
        assertFalse(wrapper.contains("afterglow_quad"));
        assertFalse(wrapper.contains("afterglow_entity"));
    }

    @Test
    void otherPackAttributesStillReadAsZero() throws Exception {
        String b = body(vert(QUAD, "attribute vec4 mc_Entity;\nattribute vec3 at_velocity;\nvoid main() { gl_Position = ftransform() + vec4(at_velocity, mc_Entity.x); }\n"));
        assertTrue(b.contains("vec3 at_velocity = vec3(0);"), b);
    }

    @Test
    void fallbackLayoutGivesConstantsAndStillReadsTheBlockId() throws Exception {
        Result r = vert(FALLBACK, FULL);
        String s = r.source();
        assertFalse(r.usesQuadFetch());
        assertFalse(s.contains("samplerBuffer"));
        assertTrue(s.contains("#define afterglow_Normal vec3(0.0, 1.0, 0.0)"));
        String b = body(r);
        assertTrue(b.contains("vec4 at_tangent = vec4(1.0, 0.0, 0.0, 1.0);"), b);
        assertTrue(b.contains("vec4 mc_midTexCoord = vec4(0);"), b);
        assertTrue(s.contains("mc_Entity = vec4(afterglow_entity());"));
    }

    @Test
    void terrainLightmapCoordinateIgnoresTheSpareBits() throws Exception {
        for (VertexLayout layout : new VertexLayout[] {QUAD, FALLBACK}) {
            String s = vert(layout, "void main() { gl_Position = ftransform(); }\n").source();
            assertTrue(s.contains("#define afterglow_MultiTexCoord1 vec4(vec2(UV2 & 255), 0.0, 1.0)"), s);
        }
        // Entity vertices carry a code there too since slice 12.
        String entity = vert(VertexLayout.of(DrawKind.ENTITY), "void main() { gl_Position = ftransform(); }\n").source();
        assertTrue(entity.contains("#define afterglow_MultiTexCoord1 vec4(vec2(UV2 & 255), 0.0, 1.0)"));
        String particle = vert(VertexLayout.of(DrawKind.PARTICLE), "void main() { gl_Position = ftransform(); }\n").source();
        assertTrue(particle.contains("#define afterglow_MultiTexCoord1 vec4(vec2(UV2), 0.0, 1.0)"));
    }

    @Test
    void entitiesReadTheirOverlayAsTheThirdTextureCoordinate() throws Exception {
        String main = "void main() { gl_Position = ftransform() + gl_MultiTexCoord2 * 0.0; }\n";
        String entity = vert(VertexLayout.of(DrawKind.ENTITY), main).source();
        assertTrue(entity.contains("#define afterglow_MultiTexCoord2 vec4(vec2(UV1), 0.0, 1.0)"), entity);
        assertTrue(entity.contains("afterglow_ftransform() + afterglow_MultiTexCoord2 * 0.0"), entity);
        // Terrain has no overlay: it reads as an entity that is neither hurt nor flashing.
        String terrain = vert(FALLBACK, main).source();
        assertTrue(terrain.contains("#define afterglow_MultiTexCoord2 vec4(0.0, 10.0, 0.0, 1.0)"), terrain);
    }

    @Test
    void entityProgramsGetNoQuadValues() throws Exception {
        Result r = vert(VertexLayout.of(DrawKind.ENTITY), "attribute vec4 at_tangent;\nvoid main() { gl_Position = ftransform() + at_tangent; }\n");
        assertTrue(body(r).contains("vec4 at_tangent = vec4(0);"));
        assertFalse(r.usesQuadFetch());
        // Their main is wrapped only to hand the vertex's code on.
        assertTrue(body(r).contains("void afterglow_main() {"));
        assertTrue(body(r).contains("afterglow_vCode = afterglow_code();"));
    }

    @Test
    void tangentHandednessFollowsTheIrisConvention() {
        // Iris: w is the sign of dot(bitangent, cross(tangent, normal)); packs rebuild the bitangent from that.
        assertTrue(QUAD.quadFetchPrelude().contains("dot(cross(t, n), b) < 0.0 ? -1.0 : 1.0"));
    }

    @Test
    void suppliedAttributesAreDeclaredOnceInTheHeader() throws Exception {
        Result r = vert(QUAD, "#ifdef A\nattribute vec4 at_tangent;\n#else\nattribute vec4 at_tangent;\n#endif\nvoid main() { gl_Position = ftransform() + at_tangent; }\n");
        String header = r.source().substring(0, r.source().indexOf("#line 1\n"));
        assertEquals(1, header.split("vec4 at_tangent;", -1).length - 1, header);
        assertFalse(body(r).contains("vec4 at_tangent"), body(r));
        String wrapper = r.source().substring(r.source().lastIndexOf("void main()"));
        assertEquals(1, wrapper.split("at_tangent = ", -1).length - 1, wrapper);
    }
}
