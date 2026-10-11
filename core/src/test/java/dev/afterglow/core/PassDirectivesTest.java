package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class PassDirectivesTest {
    @Test
    void defaultsToBufferZero() throws Exception {
        assertArrayEquals(new int[] {0}, PassDirectives.parse("void main() {}").drawBuffers());
    }

    @Test
    void readsDrawBuffers() throws Exception {
        assertArrayEquals(new int[] {0, 3, 5}, PassDirectives.parse("/* DRAWBUFFERS:035 */").drawBuffers());
    }

    @Test
    void readsRenderTargetsAndPrefersThem() throws Exception {
        String src = "/* DRAWBUFFERS:0 */\n/* RENDERTARGETS: 2, 7 */";
        assertArrayEquals(new int[] {2, 7}, PassDirectives.parse(src).drawBuffers());
    }

    @Test
    void rejectsBuffersAboveSeven() {
        assertThrows(PackException.class, () -> PassDirectives.parse("/* DRAWBUFFERS:08 */"));
        assertThrows(PackException.class, () -> PassDirectives.parse("/* RENDERTARGETS: 0,12 */"));
    }

    @Test
    void rejectsDuplicateBuffers() {
        assertThrows(PackException.class, () -> PassDirectives.parse("/* DRAWBUFFERS:00 */"));
    }

    @Test
    void readsFormatsIncludingAliasesAndCommentedConstants() throws Exception {
        String src = "const int colortex1Format = RGBA16F;\n/*\nconst int gaux1Format = R8;\n*/";
        assertEquals(Map.of(1, BufferFormat.RGBA16_FLOAT, 4, BufferFormat.R8_UNORM), PassDirectives.parse(src).formats());
    }

    @Test
    void rgbFormatsWidenToRgba() throws Exception {
        assertEquals(BufferFormat.RGBA16_FLOAT, PassDirectives.parse("const int colortex0Format = RGB16F;").formats().get(0));
    }

    @Test
    void unknownFormatIsAnError() {
        assertThrows(PackException.class, () -> PassDirectives.parse("const int colortex0Format = BANANA;"));
    }

    @Test
    void formatConstantsForOtherBuffersAreIgnored() throws Exception {
        assertTrue(PassDirectives.parse("const int shadowcolor0Format = RGBA8;").formats().isEmpty());
    }

    @Test
    void resolvesSamplerNames() {
        assertEquals(0, SamplerNames.resolve("colortex0"));
        assertEquals(7, SamplerNames.resolve("gaux4"));
        assertEquals(3, SamplerNames.resolve("composite"));
        assertEquals(SamplerNames.DEPTH, SamplerNames.resolve("depthtex0"));
        assertEquals(SamplerNames.DEPTH_NO_TRANSLUCENTS, SamplerNames.resolve("depthtex1"));
        assertEquals(SamplerNames.DEPTH_NO_TRANSLUCENTS, SamplerNames.resolve("depthtex2"));
        assertEquals(SamplerNames.NOISE, SamplerNames.resolve("noisetex"));
        assertEquals(SamplerNames.UNSUPPORTED, SamplerNames.resolve("shadowtex0"));
        assertEquals(SamplerNames.UNSUPPORTED, SamplerNames.resolve("colortex8"));
    }
}
