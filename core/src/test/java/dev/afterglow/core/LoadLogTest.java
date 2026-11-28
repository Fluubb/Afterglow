package dev.afterglow.core;

import static dev.afterglow.core.LoadLog.Level.ERROR;
import static dev.afterglow.core.LoadLog.Level.INFO;
import static dev.afterglow.core.LoadLog.Level.OK;
import static dev.afterglow.core.LoadLog.Level.WARN;
import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.LoadLog.Entry;
import java.util.List;
import org.junit.jupiter.api.Test;

class LoadLogTest {
    @Test
    void keepsOrderAndDropsDuplicates() {
        LoadLog log = new LoadLog("P");
        log.add(WARN, "a");
        log.add(WARN, "a");
        log.add(INFO, "b");
        assertEquals(List.of(new Entry(WARN, "a"), new Entry(INFO, "b")), log.entries());
        assertEquals("P", log.pack());
    }

    @Test
    void capsAndSaysHowManyWereLeftOut() {
        LoadLog log = new LoadLog("P");
        for (int i = 0; i < 250; i++) {
            log.add(WARN, "w" + i);
        }
        assertEquals(LoadLog.MAX_ENTRIES + 1, log.entries().size());
        assertEquals(new Entry(INFO, "and 50 more (see the log)"), log.entries().getLast());
    }

    @Test
    void headlineIsTheFirstErrorElseTheFirstOk() {
        LoadLog log = new LoadLog("P");
        log.add(WARN, "w");
        log.add(OK, "Loaded with 12 programs");
        assertEquals(new Entry(OK, "Loaded with 12 programs"), log.headline());
        assertEquals(WARN, log.worst());
        log.add(ERROR, "Failed: x");
        assertEquals(ERROR, log.worst());
        assertEquals(new Entry(ERROR, "Failed: x"), log.headline());
    }

    @Test
    void anEmptyLogIsOkWithNoHeadline() {
        LoadLog log = new LoadLog("P");
        assertEquals(OK, log.worst());
        assertNull(log.headline());
    }

    @Test
    void blankAndNullTextIsIgnored() {
        LoadLog log = new LoadLog("P");
        log.add(WARN, null);
        log.add(WARN, "  ");
        assertEquals(List.of(), log.entries());
    }

    @Test
    void entriesCannotBeChangedFromOutside() {
        LoadLog log = new LoadLog("P");
        log.add(INFO, "x");
        assertThrows(UnsupportedOperationException.class, () -> log.entries().clear());
    }
}
