package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PreviewLayoutTest {
    @Test
    void logoIsSquareAndClamped() {
        assertEquals(40, PreviewLayout.of(0, 0, 150, 300).logoSize());
        assertEquals(50, PreviewLayout.of(0, 0, 250, 300).logoSize());
        assertEquals(64, PreviewLayout.of(0, 0, 400, 300).logoSize());
    }

    @Test
    void titleSitsBesideTheLogo() {
        PreviewLayout l = PreviewLayout.of(100, 40, 300, 260);
        assertEquals(100, l.logoX());
        assertEquals(40, l.logoY());
        assertEquals(100 + l.logoSize() + 8, l.textX());
        assertEquals(300 - l.logoSize() - 8, l.textWidth());
    }

    @Test
    void textIsCentredOnTheLogo() {
        PreviewLayout l = PreviewLayout.of(0, 0, 400, 300);
        assertEquals((64 - 34) / 2, l.textY());
        assertEquals((40 - 34) / 2, PreviewLayout.of(0, 0, 150, 300).textY());
    }

    @Test
    void buttonsThenLogBelowTheHeader() {
        PreviewLayout l = PreviewLayout.of(0, 10, 400, 300);
        assertEquals(10 + 64 + 8, l.buttonsY());
        assertEquals(l.buttonsY() + 20 + 8, l.logY());
        assertEquals(0, l.logX());
        assertEquals(400, l.logWidth());
    }

    @Test
    void logFillsTheRestAndNeverGoesNegative() {
        PreviewLayout l = PreviewLayout.of(0, 0, 300, 260);
        assertEquals(260, l.logY() + l.logHeight());
        assertEquals(0, PreviewLayout.of(0, 0, 300, 40).logHeight());
    }

    @Test
    void aShortPaneHasNoRoomForTheLogBox() {
        // 854x480 at GUI scale 3: the preview pane is 122 by 82.
        assertFalse(PreviewLayout.of(148, 40, 122, 82).logFits());
        assertTrue(PreviewLayout.of(0, 0, 300, 260).logFits());
        assertFalse(PreviewLayout.of(0, 0, 320, 64 + 8 + 20 + 8 + PreviewLayout.MIN_LOG_HEIGHT - 1).logFits());
        assertTrue(PreviewLayout.of(0, 0, 320, 64 + 8 + 20 + 8 + PreviewLayout.MIN_LOG_HEIGHT).logFits());
    }
}
