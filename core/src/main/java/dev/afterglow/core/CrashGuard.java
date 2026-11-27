package dev.afterglow.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Notices when the game keeps dying while a shader pack is loading, so the next start can run without shaders.
 *
 * <p>Java failures while loading are caught and fall back to Afterglow Default; this is for what cannot be caught: a
 * graphics driver taking the whole game down while pipelines compile or the first frames draw. A file is written
 * before each load ({@link #loading}) and removed once the pack has drawn for a while ({@link #settled}) or the game
 * quits normally ({@link #quit}). A start that finds the file knows the last session ended while the pack named in it
 * was loading; after {@link #LIMIT} such ends in a row, {@link #tripped} is true and the file is cleared.
 */
public final class CrashGuard {
    /** Loads in a row that ended the game before the safe start. */
    public static final int LIMIT = 2;

    private final Path file;
    /** Sessions in a row that ended while loading, before this one. */
    private final int ends;
    private final String pack;
    private boolean armed;

    private CrashGuard(Path file, int ends, String pack) {
        this.file = file;
        this.ends = ends;
        this.pack = pack;
    }

    /** Reads what the last session left; a file that cannot be read counts as one end. */
    public static CrashGuard open(Path file) {
        if (!Files.isRegularFile(file)) {
            return new CrashGuard(file, 0, "");
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            int count = lines.isEmpty() ? 1 : Integer.parseInt(lines.getFirst().trim());
            return new CrashGuard(file, Math.max(1, count), lines.size() > 1 ? lines.get(1) : "");
        } catch (IOException | NumberFormatException e) {
            return new CrashGuard(file, 1, "");
        }
    }

    /** True when the last {@link #LIMIT} sessions ended while a pack was loading: start without shaders. */
    public boolean tripped() {
        return ends >= LIMIT;
    }

    /** The pack that was loading when the last session ended, or empty. */
    public String pack() {
        return pack;
    }

    /** After a safe start: counting starts again. */
    public void reset() throws IOException {
        Files.deleteIfExists(file);
    }

    /** Called just before a pack loads: if the game dies before {@link #settled}, the next start counts it. */
    public void loading(String packName) throws IOException {
        Files.createDirectories(file.getParent());
        int count = tripped() ? 1 : ends + 1;
        Files.writeString(file, count + "\n" + packName + "\n", StandardCharsets.UTF_8);
        armed = true;
    }

    /** The pack has loaded and drawn for a while: it did not take the game down. */
    public void settled() throws IOException {
        if (armed) {
            armed = false;
            Files.deleteIfExists(file);
        }
    }

    /** The game is quitting normally. */
    public void quit() throws IOException {
        settled();
    }
}
