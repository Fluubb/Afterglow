package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LogDisclosureTest {
    private final Object loadA = new Object();
    private final Object loadB = new Object();

    @Test
    void closedByDefault() {
        LogDisclosure d = new LogDisclosure();
        assertFalse(d.open(loadA, false));
    }

    @Test
    void opensByItselfWhenThePackFailed() {
        LogDisclosure d = new LogDisclosure();
        assertTrue(d.open(loadA, true));
    }

    @Test
    void theBarOpensAndClosesIt() {
        LogDisclosure d = new LogDisclosure();
        d.open(loadA, false);
        d.toggle();
        assertTrue(d.open(loadA, false));
        d.toggle();
        assertFalse(d.open(loadA, false));
    }

    @Test
    void aFailureClosedByThePlayerStaysClosedUntilTheNextLoad() {
        LogDisclosure d = new LogDisclosure();
        d.open(loadA, true);
        d.toggle();
        assertFalse(d.open(loadA, true));
        // A reload that fails again opens it again.
        assertTrue(d.open(loadB, true));
    }

    @Test
    void aLoadThatFailsLaterOpensIt() {
        // A pack that loaded, then failed during a frame: the same load, now failed.
        LogDisclosure d = new LogDisclosure();
        assertFalse(d.open(loadA, false));
        assertTrue(d.open(loadA, true));
    }

    @Test
    void aNewLoadThatIsFineCloses() {
        LogDisclosure d = new LogDisclosure();
        d.open(loadA, false);
        d.toggle();
        assertFalse(d.open(loadB, false));
    }

    @Test
    void noLoadCountsAsItsOwnState() {
        // The pack shown is not the one in use: null. Opening it there, then showing a load, starts that load's own way.
        LogDisclosure d = new LogDisclosure();
        d.open(null, false);
        d.toggle();
        assertTrue(d.open(null, false));
        assertFalse(d.open(loadA, false));
    }
}
