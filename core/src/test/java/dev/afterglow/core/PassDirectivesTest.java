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
    void readsBuffersUpToFifteenAndRejectsTheRest() throws Exception {
        assertArrayEquals(new int[] {0, 8}, PassDirectives.parse("/* DRAWBUFFERS:08 */").drawBuffers());
        assertArrayEquals(new int[] {0, 12, 15}, PassDirectives.parse("/* RENDERTARGETS: 0,12,15 */").drawBuffers());
        assertArrayEquals(new int[] {12}, PassDirectives.parse("/* RENDERTARGETS: 12 */").drawBuffers());
        PackException e = assertThrows(PackException.class, () -> PassDirectives.parse("/* RENDERTARGETS: 0,16 */"));
        assertTrue(e.getMessage().contains("not in the range 0 to 15"), e.getMessage());
        assertThrows(PackException.class, () -> PassDirectives.parse("/* DRAWBUFFERS:0A */"));
    }

    @Test
    void readsFormatsOfTheHigherBuffers() throws Exception {
        PassDirectives d = PassDirectives.parse("const int colortex12Format = RGBA8;\nconst int colortex8Format = RGBA16F;\n");
        assertEquals(BufferFormat.byLegacyName("RGBA8").orElseThrow(), d.formats().get(12));
        assertEquals(BufferFormat.byLegacyName("RGBA16F").orElseThrow(), d.formats().get(8));
        assertTrue(PassDirectives.parse("const int colortex16Format = RGBA8;").formats().isEmpty());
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
        assertEquals(SamplerNames.DEPTH_NO_HAND, SamplerNames.resolve("depthtex2"));
        assertEquals(SamplerNames.NOISE, SamplerNames.resolve("noisetex"));
        assertEquals(SamplerNames.UNSUPPORTED, SamplerNames.resolve("specular"));
        assertEquals(8, SamplerNames.resolve("colortex8"));
        assertEquals(9, SamplerNames.resolve("colortex9"));
        assertEquals(10, SamplerNames.resolve("colortex10"));
        assertEquals(15, SamplerNames.resolve("colortex15"));
        assertEquals(SamplerNames.UNSUPPORTED, SamplerNames.resolve("colortex16"));
        assertEquals(SamplerNames.UNSUPPORTED, SamplerNames.resolve("colortex1x"));
        assertEquals(SamplerNames.UNSUPPORTED, SamplerNames.resolve("colortex"));
        assertEquals(16, SamplerNames.COLOR_BUFFERS);
    }

    @Test
    void mipmappedBuffersAreThoseAProgramSwitchesOn() {
        assertArrayEquals(new int[] {0, 4, 9}, PassDirectives.mipmapped("""
            const bool colortex9MipmapEnabled = true;
            const bool colortex0MipmapEnabled=true;
            const bool gaux1MipmapEnabled = true;
            const bool colortex2MipmapEnabled = false;
            const bool colortex3Clear = false;
            const bool shadowtex0MipmapEnabled = true;
            """));
        assertArrayEquals(new int[0], PassDirectives.mipmapped("void main() {}"));
    }

    @Test
    void lowPrecisionFormatsTakeTheNextOneUp() throws Exception {
        for (String name : java.util.List.of("R3_G3_B2", "RGB4", "RGB5", "RGB565", "RGBA2", "RGBA4", "RGB5_A1")) {
            assertEquals(BufferFormat.RGBA8_UNORM, PassDirectives.parse("const int colortex1Format = " + name + ";").formats().get(1), name);
        }
        for (String name : java.util.List.of("RGB10", "RGB12", "RGBA12")) {
            assertEquals(BufferFormat.RGBA16_UNORM, PassDirectives.parse("const int colortex1Format = " + name + ";").formats().get(1), name);
        }
        assertEquals(BufferFormat.RGBA8_SNORM, BufferFormat.byLegacyName("RG8_SNORM").orElseThrow());
        assertEquals(BufferFormat.RGBA16_SNORM, BufferFormat.byLegacyName("R16_SNORM").orElseThrow());
        assertEquals(BufferFormat.RG11B10_FLOAT, BufferFormat.byLegacyName("RGB9_E5").orElseThrow());
    }
}
