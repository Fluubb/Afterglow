package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MidBlockTest {
    static int[] cell(float... corners) {
        float[] x = new float[4], y = new float[4], z = new float[4];
        for (int i = 0; i < 4; i++) {
            x[i] = corners[i * 3];
            y[i] = corners[i * 3 + 1];
            z[i] = corners[i * 3 + 2];
        }
        return MidBlock.cell(x, y, z);
    }

    @Test
    void theTopOfAFullBlockIsInThatBlock() {
        // Block (2, 5, 3): its top face at y = 6, wound so the normal points up.
        assertArrayEquals(new int[] {2, 5, 3}, cell(2, 6, 3, 2, 6, 4, 3, 6, 4, 3, 6, 3));
    }

    @Test
    void theNorthFaceOfAFullBlockIsInThatBlock() {
        // Block (0, 0, 0): its face at z = 0, normal towards -z.
        assertArrayEquals(new int[] {0, 0, 0}, cell(1, 0, 0, 0, 0, 0, 0, 1, 0, 1, 1, 0));
    }

    @Test
    void aSlabTopIsInsideItsBlock() {
        assertArrayEquals(new int[] {4, 1, 4}, cell(4, 1.5f, 4, 4, 1.5f, 5, 5, 1.5f, 5, 5, 1.5f, 4));
    }

    @Test
    void aPlantsCrossedQuadIsInItsBlock() {
        // A diagonal quad of a flower in block (7, 2, 9).
        assertArrayEquals(new int[] {7, 2, 9}, cell(7.15f, 2, 9.15f, 7.85f, 2, 9.85f, 7.85f, 3, 9.85f, 7.15f, 3, 9.15f));
    }

    @Test
    void cellsPackIntoFifteenBits() {
        assertEquals(0, MidBlock.packCell(new int[] {-8, -8, -8}));
        assertEquals(31 | (31 << 5) | (31 << 10), MidBlock.packCell(new int[] {23, 23, 23}));
        assertEquals(8 | (9 << 5) | (10 << 10), MidBlock.packCell(new int[] {0, 1, 2}));
        assertEquals(31, MidBlock.packCell(new int[] {40, -8, -8}) & 31, "clamped");
    }
}
