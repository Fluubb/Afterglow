package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ImageSizeTest {
    static ImageDirectives complementary(int n) throws Exception {
        int h = Math.min(n / 2, 256);
        return ImageDirectives.parse("image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false " + n + " " + h + " " + n + "\n"
            + "image.floodfill_img = floodfill_sampler rgba rgba16f half_float false false " + n + " " + h + " " + n + "\n"
            + "image.floodfill_img_copy = floodfill_sampler_copy rgba rgba16f half_float false false " + n + " " + h + " " + n + "\n");
    }

    @Test
    void fitsWhenSmall() throws Exception {
        assertTrue(complementary(192).tooLarge(1920, 1080, 16384, 2048, Long.MAX_VALUE, 6L << 30).isEmpty());
    }

    @Test
    void tooMuchMemoryNamesTheTotal() throws Exception {
        // 1024x256x1024: 512 MiB of r16ui and 2 GiB for each flood-fill image.
        String reason = complementary(1024).tooLarge(1920, 1080, 16384, 2048, Long.MAX_VALUE, 3L << 30).orElseThrow();
        assertTrue(reason.contains("4608 MiB"), reason);
    }

    @Test
    void buffersCountAndHaveALimitOfTheirOwn() throws Exception {
        ImageDirectives d = ImageDirectives.parse("bufferObject.0 = 810549248\n");
        assertTrue(d.tooLarge(1920, 1080, 16384, 2048, 4L << 30, 6L << 30).isEmpty());
        String range = d.tooLarge(1920, 1080, 16384, 2048, 128L << 20, 6L << 30).orElseThrow();
        assertTrue(range.contains("bufferObject.0") && range.contains("773 MiB"), range);
        String memory = d.tooLarge(1920, 1080, 16384, 2048, 4L << 30, 512L << 20).orElseThrow();
        assertTrue(memory.contains("773 MiB"), memory);
    }

    @Test
    void tooLargeASide() throws Exception {
        String reason = complementary(1024).tooLarge(1920, 1080, 16384, 512, Long.MAX_VALUE, 64L << 30).orElseThrow();
        assertTrue(reason.contains("voxel_img") && reason.contains("1024x256x1024"), reason);
    }

    @Test
    void cloudImagesFollowTheLevelSize() throws Exception {
        ImageDirectives d = ImageDirectives.parse("image.clouds_img = clouds_sampler rgba rgba16f half_float false true 0.5 0.5\n");
        assertArrayEquals(new int[] {640, 360, 1}, d.images().get(0).size(1280, 720));
    }
}
