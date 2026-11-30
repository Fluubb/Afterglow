package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class ImageDirectivesTest {
    @Test
    void complementarysThreeImages() throws Exception {
        ImageDirectives d = ImageDirectives.parse("""
            shadow.culling = reversed
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 192 96 192
            image.floodfill_img = floodfill_sampler rgba rgba16f half_float false false 192 96 192
            image.puddle_img = none red_integer R8UI unsigned_int true false 128 128
            """);
        assertEquals(3, d.images().size());
        ImageDirectives.Image voxel = d.images().get(0);
        assertEquals("voxel_img", voxel.name());
        assertEquals("voxel_sampler", voxel.sampler());
        assertEquals(ImageFormat.R16UI, voxel.format());
        assertTrue(voxel.clear());
        assertFalse(voxel.relative());
        assertEquals(3, voxel.dimensions());
        assertArrayEquals(new int[] {192, 96, 192}, voxel.size(1920, 1080));
        assertFalse(d.images().get(1).clear());
        ImageDirectives.Image puddle = d.images().get(2);
        assertNull(puddle.sampler());
        assertEquals(2, puddle.dimensions());
        assertArrayEquals(new int[] {128, 128, 1}, puddle.size(1920, 1080));
        assertTrue(d.buffers().isEmpty());
    }

    @Test
    void bindingsAreTwoPerImageInSetOne() throws Exception {
        ImageDirectives d = ImageDirectives.parse("""
            image.a = a_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.b = none rgba rgba8 unsigned_byte false false 4 4
            image.c = c_sampler rgba rgba16f half_float false false 8 8 8
            """);
        var b = d.bindings();
        assertEquals(new ImageDirectives.Binding(0, true, "layout(set = 1, binding = 0, r16ui)"), b.get("a"));
        assertEquals(new ImageDirectives.Binding(1, false, "layout(set = 1, binding = 1)"), b.get("a_sampler"));
        assertEquals(new ImageDirectives.Binding(2, true, "layout(set = 1, binding = 2, rgba8)"), b.get("b"));
        assertFalse(b.containsKey("none"));
        assertEquals(new ImageDirectives.Binding(4, true, "layout(set = 1, binding = 4, rgba16f)"), b.get("c"));
        assertEquals(new ImageDirectives.Binding(5, false, "layout(set = 1, binding = 5)"), b.get("c_sampler"));
    }

    @Test
    void relativeImagesFollowTheScreen() throws Exception {
        ImageDirectives.Image half = ImageDirectives.parse(
            "image.half = half_sampler rgba rgba16f half_float false true 0.5 0.5\n").images().get(0);
        assertTrue(half.relative());
        assertEquals(2, half.dimensions());
        assertArrayEquals(new int[] {960, 540, 1}, half.size(1920, 1080));
        assertArrayEquals(new int[] {1, 1, 1}, half.size(1, 1));
    }

    @Test
    void genericRgbaIsRgba8() throws Exception {
        assertEquals(ImageFormat.RGBA8, ImageDirectives.parse(
            "image.p = p_sampler RGBA RGBA unsigned_byte false false 64 64\n").images().get(0).format());
    }

    @Test
    void storageBuffersComeAfterTheImagesInSetOne() throws Exception {
        ImageDirectives d = ImageDirectives.parse("""
            image.a = a_sampler red_integer r16ui unsigned_int true false 8 8 8
            bufferObject.0 = 5376
            bufferObject.3 = SIZE
            """, java.util.Map.of("SIZE", "1024"));
        assertEquals(java.util.List.of(new ImageDirectives.Buffer(0, 5376), new ImageDirectives.Buffer(3, 1024)), d.buffers());
        assertEquals(new ImageDirectives.Binding(2, true, "layout(std430, set = 1, binding = 2)"), d.bindings().get("bufferObject.0"));
        assertEquals(new ImageDirectives.Binding(5, true, "layout(std430, set = 1, binding = 5)"), d.bindings().get("bufferObject.3"));
    }

    @Test
    void relativeBuffersFollowTheScreenAndALaterLineWins() throws Exception {
        // Shrimple: bufferObject.5=0 first, a relative bufferObject.5 later; Iris keeps the last line of a key.
        ImageDirectives d = ImageDirectives.parse("bufferObject.5 = 0\nbufferObject.2 = 64\nbufferObject.2 = 32\n"
            + "bufferObject.5 = 8 true 0.125 0.125\nbufferObject.7 = 16\nbufferObject.7 = 0\n");
        assertEquals(java.util.List.of(new ImageDirectives.Buffer(2, 32), new ImageDirectives.Buffer(5, 8, true, 0.125f, 0.125f)),
            d.buffers());
        assertEquals(8L * 240 * 135, d.buffers().get(1).bytes(1920, 1080));
        assertEquals(32L, d.buffers().get(0).bytes(1920, 1080));
        assertEquals(8L, d.buffers().get(1).bytes(1, 1));
    }

    @Test
    void badBufferLinesFail() {
        for (String line : java.util.List.of("bufferObject.0 = -1", "bufferObject.0 = lots", "bufferObject.16 = 64",
                "bufferObject.0 = 64 true 0 1.0", "bufferObject.0 = 64 maybe 1.0 1.0", "bufferObject.0 = 64 true 1.0")) {
            assertThrows(PackException.class, () -> ImageDirectives.parse(line + "\n"), line);
        }
    }

    @Test
    void badLinesFailWithTheirLine() {
        for (String line : List.of(
                "image.a = s rgb rgb8 unsigned_byte false false 4 4",
                "image.a = s rgba nonsense float false false 4 4",
                "image.a = s rgba rgba8 unsigned_byte false false 4",
                "image.a = s rgba rgba8 unsigned_byte maybe false 4 4",
                "image.a = s rgba rgba8 unsigned_byte false true 0.5",
                "image.a = s rgba rgba8 unsigned_byte false false 0 4")) {
            PackException e = assertThrows(PackException.class, () -> ImageDirectives.parse("\n" + line + "\n"), line);
            assertTrue(e.getMessage().contains("shaders.properties:2"), e.getMessage());
        }
    }

    @Test
    void aNameUsedTwiceFails() {
        assertThrows(PackException.class, () -> ImageDirectives.parse("""
            image.a = s rgba rgba8 unsigned_byte false false 4 4
            image.b = s rgba rgba8 unsigned_byte false false 4 4
            """));
    }

    @Test
    void bytesOfEveryFormat() {
        assertEquals(2, ImageFormat.R16UI.bytes());
        assertEquals(8, ImageFormat.RGBA16F.bytes());
        assertEquals(4, ImageFormat.R11F_G11F_B10F.bytes());
        assertEquals(16, ImageFormat.RGBA32UI.bytes());
        assertEquals(ImageFormat.Kind.UINT, ImageFormat.R8UI.kind());
        assertEquals(ImageFormat.Kind.INT, ImageFormat.RG16I.kind());
        assertEquals(ImageFormat.Kind.FLOAT, ImageFormat.RGBA8_SNORM.kind());
        assertEquals("rgb10_a2ui", ImageFormat.RGB10_A2UI.glsl());
    }

    @Test
    void sizesMayBeMacros() throws Exception {
        ImageDirectives.Image wsr = ImageDirectives.parse(
            "image.wsr_img = wsr_sampler red_integer r16ui unsigned_int true false COLORED_LIGHTING 64 COLORED_LIGHTING\n",
            java.util.Map.of("COLORED_LIGHTING", "256")).images().get(0);
        assertArrayEquals(new int[] {256, 64, 256}, wsr.size(1, 1));
    }
}
