package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SurfaceCullTest {
    /** Every column has its lowest surface at the given height. */
    static SurfaceCull flat(int surface) {
        return new SurfaceCull(0, 0, 4, (x, z) -> surface);
    }

    @Test
    void sectionsAtAndAboveTheSurfaceAreKept() {
        SurfaceCull cull = flat(64);
        assertTrue(cull.keep(0, 4, 0));   // 64..79: the surface itself
        assertTrue(cull.keep(0, 5, 0));   // above it
        assertTrue(cull.keep(0, 3, 0));   // 48..63: top 64 >= 64 - 8
    }

    @Test
    void sectionsWellBelowTheSurfaceAreCulled() {
        SurfaceCull cull = flat(64);
        assertFalse(cull.keep(0, 2, 0));  // 32..47: top 48 < 56
        assertFalse(cull.keep(0, -2, 0));
    }

    @Test
    void theMarginKeepsASectionWhoseTopIsWithinEightBlocks() {
        assertTrue(flat(70).keep(0, 3, 0));   // top 64 >= 62
        assertFalse(flat(73).keep(0, 3, 0));  // top 64 < 65
    }

    @Test
    void cliffFaceBesideLowGroundIsKept() {
        // Column (0,0) rises to 120; its neighbour (1,0) is at 64. A section of (0,0) at 64..79 is the cliff face.
        SurfaceCull cull = new SurfaceCull(0, 0, 4, (x, z) -> x == 1 && z == 0 ? 64 : 120);
        assertTrue(cull.keep(0, 4, 0));
        assertFalse(cull.keep(-3, 4, -3));   // far from the low column: under 120
    }

    @Test
    void unknownColumnKeepsEverything() {
        SurfaceCull cull = new SurfaceCull(0, 0, 4, (x, z) -> x == 2 && z == 2 ? SurfaceCull.UNKNOWN : 120);
        assertTrue(cull.keep(1, -4, 1));     // (2,2) is a neighbour of (1,1)
        assertTrue(cull.keep(3, -4, 3));
        assertFalse(cull.keep(-2, -4, -2));
    }

    @Test
    void aChunksSurfaceIsItsLowestColumnEvenOneFarFromAnyFixedPoint() {
        // A 1x1 shaft at local (5, 6) down to 20 in a plateau at 100.
        assertEquals(20, SurfaceCull.chunkSurface(-64, (x, z) -> x == 5 && z == 6 ? 20 : 100));
    }

    @Test
    void aChunkWithAnEmptyColumnIsUnknown() {
        assertEquals(SurfaceCull.UNKNOWN, SurfaceCull.chunkSurface(-64, (x, z) -> x == 15 && z == 0 ? -64 : 100));
    }

    @Test
    void columnsSampledOnTheSameFrameFallDueOnDifferentFrames() {
        int period = 40;
        int columns = 441;
        int[] dueOn = new int[period];
        for (long key = 0; key < columns; key++) {
            long stamp = SurfaceCull.firstStamp(key * 0x1_0000_0001L, 1000, period);
            assertTrue(stamp <= 1000 && stamp > 1000 - period);
            dueOn[(int) ((stamp + period) - 1001)]++;
        }
        for (int n : dueOn) {
            assertTrue(n <= 3 * columns / period, "at most three times the even share fall due on one frame: " + n);
        }
    }

    @Test
    void outsideTheGridEverythingIsKept() {
        assertTrue(flat(200).keep(9, 0, 9));
    }
}
