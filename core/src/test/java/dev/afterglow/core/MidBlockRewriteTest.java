package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MidBlockRewriteTest {
    static final String VERTEX = """
        #version 120
        attribute vec3 at_midBlock;
        varying vec3 mid;
        void main() { gl_Position = ftransform(); mid = at_midBlock; }
        """;

    @Test
    void theShadowQuadFetchSuppliesIt() throws Exception {
        GlslRewriter.Result r = GlslRewriter.rewriteGbuffer(VERTEX, Stage.VERTEX, VertexLayout.shadowQuadFetch(), new int[0],
            GlslRewriter.Varyings.NONE, Map.of());
        assertTrue(r.usesQuadFetch());
        assertTrue(r.source().contains("at_midBlock = vec3(afterglow_quadMidBlock());"), r.source());
        try (ShadercValidator v = new ShadercValidator()) {
            for (String defines : new String[] {"", "#define MULTIDRAW_TERRAIN\n"}) {
                String full = IncludeExpander.expand(PackCompiler.withDefines(r.source(), defines), VanillaStandIns.INCLUDES);
                assertEquals(Optional.empty(), v.validate(full, Stage.VERTEX, "shadow"));
            }
            String sodium = VertexLayout.forSodium(r.source());
            assertTrue(sodium.contains("a_AfterglowBlock.y"), sodium);
            assertEquals(Optional.empty(), v.validate(IncludeExpander.expand(sodium, VanillaStandIns.INCLUDES), Stage.VERTEX, "shadow"));
        }
    }

    @Test
    void withoutTheQuadFetchItIsZero() throws Exception {
        GlslRewriter.Result r = GlslRewriter.rewriteGbuffer(VERTEX, Stage.VERTEX, VertexLayout.shadow(), new int[0],
            GlslRewriter.Varyings.NONE, Map.of());
        assertTrue(r.source().contains("vec3 at_midBlock = vec3(0);"), r.source());
    }
}
