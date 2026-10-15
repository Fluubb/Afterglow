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
        assertTrue(complementary(192).tooLarge(1920, 1080, 16384, 2048, 6L << 30).isEmpty());
    }

    @Test
    void tooMuchMemoryNamesTheTotal() throws Exception {
        // 1024x256x1024: 512 MiB of r16ui and 2 GiB for each flood-fill image.
        String reason = complementary(1024).tooLarge(1920, 1080, 16384, 2048, 3L << 30).orElseThrow();
        assertTrue(reason.contains("4608 MiB"), reason);
    }

    @Test
    void tooLargeASide() throws Exception {
        String reason = complementary(1024).tooLarge(1920, 1080, 16384, 512, 64L << 30).orElseThrow();
        assertTrue(reason.contains("voxel_img") && reason.contains("1024x256x1024"), reason);
    }
}
