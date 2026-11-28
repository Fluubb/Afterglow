package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CrashGuardTest {
    @TempDir
    Path dir;

    private Path file() {
        return dir.resolve("afterglow").resolve("crash-guard.txt");
    }

    @Test
    void aFirstStartIsNotTripped() {
        assertFalse(CrashGuard.open(file()).tripped());
    }

    @Test
    void twoSessionsEndingWhileLoadingTripIt() throws Exception {
        CrashGuard first = CrashGuard.open(file());
        first.loading("Pack.zip");
        // The game dies here: nothing settles.
        CrashGuard second = CrashGuard.open(file());
        assertFalse(second.tripped());
        second.loading("Pack.zip");
        CrashGuard third = CrashGuard.open(file());
        assertTrue(third.tripped());
        assertEquals("Pack.zip", third.pack());
        third.reset();
        assertFalse(Files.exists(file()));
        assertFalse(CrashGuard.open(file()).tripped());
    }

    @Test
    void aLoadThatSettlesClearsTheCount() throws Exception {
        CrashGuard first = CrashGuard.open(file());
        first.loading("Pack.zip");
        CrashGuard second = CrashGuard.open(file());
        second.loading("Pack.zip");
        second.settled();
        assertFalse(Files.exists(file()));
        assertFalse(CrashGuard.open(file()).tripped());
    }

    @Test
    void quittingNormallyIsNotAnEnd() throws Exception {
        CrashGuard guard = CrashGuard.open(file());
        guard.loading("Pack.zip");
        guard.quit();
        assertFalse(CrashGuard.open(file()).tripped());
    }

    @Test
    void settlingWithoutALoadLeavesTheFileAlone() throws Exception {
        CrashGuard first = CrashGuard.open(file());
        first.loading("Pack.zip");
        // A new session that has not loaded anything yet does not clear what the last one left.
        CrashGuard second = CrashGuard.open(file());
        second.settled();
        assertTrue(Files.exists(file()));
    }

    @Test
    void anUnreadableFileCountsAsOneEnd() throws Exception {
        Files.createDirectories(file().getParent());
        Files.writeString(file(), "not a number\n");
        CrashGuard guard = CrashGuard.open(file());
        assertFalse(guard.tripped());
        guard.loading("Pack.zip");
        assertTrue(CrashGuard.open(file()).tripped());
    }
}
