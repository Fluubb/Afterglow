package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TaauHistoryTest {
    static TaauHistory.Frame at(int frame, float x) {
        return new TaauHistory.Frame(frame, 1920, 1080, 960, 540, "minecraft:overworld", x, 64f, 0f);
    }

    @Test
    void consecutiveFramesInOnePlaceKeepTheHistory() {
        assertFalse(TaauHistory.resets(at(10, 0f), at(11, 0.3f)));
    }

    @Test
    void theFirstFrameAndAMissedFrameReset() {
        assertTrue(TaauHistory.resets(null, at(11, 0f)));
        assertTrue(TaauHistory.resets(at(10, 0f), at(12, 0f)));
    }

    @Test
    void aJumpOfMoreThanSixteenBlocksResets() {
        assertFalse(TaauHistory.resets(at(10, 0f), at(11, 16f)));
        assertTrue(TaauHistory.resets(at(10, 0f), at(11, 16.5f)));
    }

    @Test
    void aNewSizeScaleOrDimensionResets() {
        TaauHistory.Frame before = at(10, 0f);
        assertTrue(TaauHistory.resets(before, new TaauHistory.Frame(11, 1280, 720, 960, 540, "minecraft:overworld", 0f, 64f, 0f)));
        assertTrue(TaauHistory.resets(before, new TaauHistory.Frame(11, 1920, 1080, 1280, 720, "minecraft:overworld", 0f, 64f, 0f)));
        assertTrue(TaauHistory.resets(before, new TaauHistory.Frame(11, 1920, 1080, 960, 540, "minecraft:the_nether", 0f, 64f, 0f)));
    }
}
