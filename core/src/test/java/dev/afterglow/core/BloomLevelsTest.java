package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BloomLevelsTest {
    @Test
    void halvesFromHalfTheRender() {
        int[][] sizes = BloomLevels.sizes(1920, 1080, 6);
        assertEquals(6, sizes.length);
        assertArrayEquals(new int[] {960, 540}, sizes[0]);
        assertArrayEquals(new int[] {480, 270}, sizes[1]);
        assertArrayEquals(new int[] {30, 17}, sizes[5]);
    }

    @Test
    void oddSizesRoundUp() {
        int[][] sizes = BloomLevels.sizes(853, 479, 4);
        assertArrayEquals(new int[] {427, 240}, sizes[0]);
        assertArrayEquals(new int[] {214, 120}, sizes[1]);
    }

    @Test
    void neverBelowOneTexel() {
        for (int[] size : BloomLevels.sizes(3, 1, 6)) {
            assertTrue(size[0] >= 1 && size[1] >= 1);
        }
        assertArrayEquals(new int[] {2, 1}, BloomLevels.sizes(3, 1, 6)[0]);
        for (int[] size : BloomLevels.sizes(1, 1, 4)) {
            assertArrayEquals(new int[] {1, 1}, size);
        }
        for (int[] size : BloomLevels.sizes(0, 0, 4)) {
            assertArrayEquals(new int[] {1, 1}, size, "a window with no size still gets a chain");
        }
    }
}
