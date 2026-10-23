package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BlockVolumeTest {
    @Test
    void packsACell() {
        assertEquals(3 | 14 << 8 | 1 << 12, BlockVolume.cell(3, 14, true));
        assertEquals(7 | 15 << 8, BlockVolume.cell(7, 15, false));
        assertEquals(0, BlockVolume.cell(300, 0, false), "an id the cell cannot hold is no id");
        assertEquals(1 << 12, BlockVolume.cell(300, 0, true), "but the block still stops light");
        assertEquals(7 | 1 << 13, BlockVolume.cell(7, 0, false, true), "glass stands solid though light passes it");
        assertEquals(1 << 12, BlockVolume.cell(0, 0, true, true), "a block that stops light needs no second bit");
    }

    @Test
    void stampsASection() {
        assertEquals(1 << 31, BlockVolume.stamp(0, 0, 0));
        assertEquals((1 << 31) | (-1 & 0x7FF) | ((5 & 0x7FF) << 11) | ((2 & 0x1FF) << 22), BlockVolume.stamp(-1, 2, 5));
        assertNotEquals(BlockVolume.stamp(0, 0, 0), BlockVolume.stamp(8, 0, 0));
    }

    @Test
    void wrapsSectionsAroundTheVolume() {
        assertArrayEquals(new int[] {7, 0, 0}, BlockVolume.texelOf(-1, 0, 8, 128, 64, 128));
        assertArrayEquals(new int[] {1, 3, 2}, BlockVolume.texelOf(9, -1, 10, 128, 64, 128));
    }

    @Test
    void theWindowIsCentredOnTheNearestSectionBoundary() {
        assertEquals(-2, BlockVolume.windowStart(7, 4));
        assertEquals(-1, BlockVolume.windowStart(8, 4));
        assertEquals(-1, BlockVolume.windowStart(23, 4));
        assertEquals(0, BlockVolume.windowStart(24, 4));
        assertEquals(-3, BlockVolume.windowStart(-9, 4));
        for (int block = -100; block <= 100; block++) {
            for (int sections : new int[] {4, 6, 8, 12}) {
                int start = BlockVolume.windowStart(block, sections) * 16;
                int end = start + sections * 16;
                assertTrue(block - start >= sections * 8 - 8 && end - block >= sections * 8 - 7,
                    "camera " + block + " within 8 of the middle of " + start + ".." + end);
            }
        }
    }

    @Test
    void queuesTheWholeWindowFirstThenOnlyTheNewSlab() {
        BlockVolume volume = new BlockVolume(128, 64, 128);
        volume.moveTo(0, 0, 0);
        assertEquals(8 * 4 * 8, volume.queued());
        volume.nextSections(10_000);
        assertEquals(0, volume.queued());
        volume.moveTo(16, 0, 0);
        assertEquals(4 * 8, volume.queued());
        volume.moveTo(17, 5, 3);
        assertEquals(4 * 8, volume.queued(), "moving inside a section queues nothing more");
    }

    @Test
    void nearestSectionsComeFirst() {
        BlockVolume volume = new BlockVolume(128, 64, 128);
        volume.moveTo(5, 70, -3);
        assertArrayEquals(new int[] {0, 4, -1}, volume.nextSections(1).get(0));
        assertEquals(8 * 4 * 8 - 1, volume.queued());
    }

    @Test
    void aTexelReusedForANewSectionIsNotValidUntilFilled() {
        BlockVolume volume = new BlockVolume(128, 64, 128);
        volume.moveTo(0, 0, 0);
        volume.nextSections(10_000);
        int[] leaving = {-4, 0, 0};
        int[] entering = {4, 0, 0};
        assertArrayEquals(BlockVolume.texelOf(leaving[0], leaving[1], leaving[2], 128, 64, 128),
            BlockVolume.texelOf(entering[0], entering[1], entering[2], 128, 64, 128));
        volume.moveTo(16, 0, 0);
        Set<List<Integer>> queued = new HashSet<>();
        for (int[] s : volume.nextSections(10_000)) {
            queued.add(List.of(s[0], s[1], s[2]));
        }
        assertTrue(queued.contains(List.of(4, 0, 0)));
        assertFalse(queued.contains(List.of(-4, 0, 0)));
        assertNotEquals(BlockVolume.stamp(-4, 0, 0), BlockVolume.stamp(4, 0, 0));
    }

    @Test
    void changesOutsideTheWindowAreIgnored() {
        BlockVolume volume = new BlockVolume(128, 64, 128);
        volume.moveTo(0, 0, 0);
        volume.nextSections(10_000);
        volume.sectionChanged(4, 0, 0);
        volume.sectionUnloaded(0, 2, 0);
        assertEquals(0, volume.queued());
    }

    @Test
    void aChangedSectionIsQueuedOnce() {
        BlockVolume volume = new BlockVolume(128, 64, 128);
        volume.moveTo(0, 0, 0);
        volume.nextSections(10_000);
        volume.sectionChanged(1, 0, 1);
        volume.sectionChanged(1, 0, 1);
        volume.sectionUnloaded(1, 0, 1);
        assertEquals(1, volume.queued());
    }

    @Test
    void aResetVolumeIsWrittenAgainInFull() {
        BlockVolume volume = new BlockVolume(128, 64, 128);
        volume.moveTo(0, 0, 0);
        volume.nextSections(10_000);
        volume.reset();
        volume.moveTo(0, 0, 0);
        assertEquals(8 * 4 * 8, volume.queued(), "new images hold nothing");
    }

    @Test
    void sectionsThatLeftTheWindowAreNotHandedOut() {
        BlockVolume volume = new BlockVolume(128, 64, 128);
        volume.moveTo(0, 0, 0);
        volume.moveTo(16 * 100, 0, 0);
        for (int[] s : volume.nextSections(10_000)) {
            assertTrue(s[0] >= 96 && s[0] < 104, "section x " + s[0] + " is outside the window");
        }
    }
}
