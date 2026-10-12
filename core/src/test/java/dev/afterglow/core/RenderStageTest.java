package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class RenderStageTest {
    static final String SOURCE = """
        #version 120
        uniform int renderStage;
        void main() { gl_FragColor = vec4(renderStage == MC_RENDER_STAGE_STARS ? 1.0 : 0.0); }
        """;

    @Test
    void theMacrosAreNumberedAsOptiFineAndIrisNumberThem() {
        assertEquals("0", RenderStage.macros().get("MC_RENDER_STAGE_NONE"));
        assertEquals("4", RenderStage.macros().get("MC_RENDER_STAGE_SUN"));
        assertEquals("5", RenderStage.macros().get("MC_RENDER_STAGE_MOON"));
        assertEquals("6", RenderStage.macros().get("MC_RENDER_STAGE_STARS"));
        assertEquals("8", RenderStage.macros().get("MC_RENDER_STAGE_TERRAIN_SOLID"));
        assertEquals("17", RenderStage.macros().get("MC_RENDER_STAGE_TERRAIN_TRANSLUCENT"));
        assertEquals("23", RenderStage.macros().get("MC_RENDER_STAGE_HAND_TRANSLUCENT"));
        assertEquals(24, RenderStage.macros().size());
    }

    @Test
    void theUniformBecomesAConstantThatIsNoneUnlessDefined() throws Exception {
        String source = SOURCE.replace("MC_RENDER_STAGE_STARS", "6");
        GlslRewriter.Result r = GlslRewriter.rewrite(source, GlslRewriter.Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS);
        assertEquals(List.of(), r.unknownUniforms());
        assertFalse(r.usesUniformBlock());
        assertTrue(r.source().contains("const int renderStage = AFTERGLOW_RENDER_STAGE;"), r.source());
        assertTrue(r.source().contains("#ifndef AFTERGLOW_RENDER_STAGE\n#define AFTERGLOW_RENDER_STAGE 0\n#endif\n"), r.source());
        assertTrue(RenderStage.readBy(r.source()));

        String stars = RenderStage.STARS.defineIn(r.source());
        assertTrue(stars.startsWith("#version"), stars);
        assertEquals("#define AFTERGLOW_RENDER_STAGE 6", stars.split("\n")[1]);
        try (ShadercValidator validator = new ShadercValidator()) {
            assertEquals(java.util.Optional.empty(), validator.validate(stars, GlslRewriter.Stage.FRAGMENT, "stars"));
            assertEquals(java.util.Optional.empty(), validator.validate(r.source(), GlslRewriter.Stage.FRAGMENT, "none"));
        }
    }

    @Test
    void aProgramThatDoesNotReadTheStageIsLeftAlone() throws Exception {
        GlslRewriter.Result r = GlslRewriter.rewrite("#version 120\nvoid main() { gl_FragColor = vec4(1.0); }\n",
            GlslRewriter.Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS);
        assertFalse(RenderStage.readBy(r.source()));
    }
}
