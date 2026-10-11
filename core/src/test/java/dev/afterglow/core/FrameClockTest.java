package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class FrameClockTest {
    @Test
    void countsTheSecondsOfUnpausedFrames() {
        FrameClock clock = new FrameClock();
        assertEquals(0.5f, clock.advance(0.5, false));
        assertEquals(0.75f, clock.advance(0.25, false));
    }

    @Test
    void standsStillWhilePausedAndCarriesOnAfterwards() {
        FrameClock clock = new FrameClock();
        clock.advance(2.0, false);
        assertEquals(2f, clock.advance(5.0, true));
        assertEquals(2f, clock.advance(5.0, true));
        assertEquals(2.5f, clock.advance(0.5, false));
    }

    @Test
    void wrapsEveryHour() {
        FrameClock clock = new FrameClock();
        clock.advance(3599.0, false);
        assertEquals(1f, clock.advance(2.0, false), 1e-3f);
    }
}
