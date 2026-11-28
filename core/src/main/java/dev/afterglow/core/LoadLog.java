package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;

/**
 * What one load of one pack had to say, for the shader pack screen: whether it loaded, and its warnings and errors,
 * in the order they came. A copy of what goes to the game's log, not a replacement. Safe to fill from the loading
 * threads while the screen reads it.
 */
public final class LoadLog {
    /** How many entries are kept; past that, one last entry says how many more there were. */
    public static final int MAX_ENTRIES = 200;

    /** In rising order of trouble. */
    public enum Level { OK, INFO, WARN, ERROR }

    public record Entry(Level level, String text) {}

    private final String pack;
    private final List<Entry> entries = new ArrayList<>();
    private int leftOut;

    public LoadLog(String pack) {
        this.pack = pack;
    }

    public String pack() {
        return pack;
    }

    /** Adds an entry, unless its text is blank or the same entry is already there. */
    public synchronized void add(Level level, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        Entry entry = new Entry(level, text.strip());
        if (entries.contains(entry)) {
            return;
        }
        if (entries.size() < MAX_ENTRIES) {
            entries.add(entry);
        } else {
            leftOut++;
        }
    }

    /** The entries in the order added, and an "and N more" line when some were left out. */
    public synchronized List<Entry> entries() {
        List<Entry> shown = new ArrayList<>(entries);
        if (leftOut > 0) {
            shown.add(new Entry(Level.INFO, "and " + leftOut + " more (see the log)"));
        }
        return List.copyOf(shown);
    }

    /** The most serious level among the entries; OK when there are none. */
    public synchronized Level worst() {
        Level worst = Level.OK;
        for (Entry entry : entries) {
            if (entry.level().compareTo(worst) > 0) {
                worst = entry.level();
            }
        }
        return worst;
    }

    /** The first error, else the first OK line, else the first entry; null when there are none. */
    public synchronized Entry headline() {
        for (Level level : new Level[] {Level.ERROR, Level.OK}) {
            for (Entry entry : entries) {
                if (entry.level() == level) {
                    return entry;
                }
            }
        }
        return entries.isEmpty() ? null : entries.getFirst();
    }
}
