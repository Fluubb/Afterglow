package dev.afterglow.core;

/**
 * Whether the shader pack screen's load log is open. It starts closed, so the screen stays uncluttered; the bar
 * above it opens and closes it; and it opens by itself when the pack failed to load. A failure the player closes stays
 * closed until the next load. Each load is told apart by identity (the screen passes its LoadLog, or null for none).
 */
public final class LogDisclosure {
    private boolean seen;
    private Object load;
    private boolean failed;
    private boolean open;

    /** Whether the log is open while load is shown; failed is whether that load failed. */
    public boolean open(Object load, boolean failed) {
        if (!seen || load != this.load) {
            seen = true;
            this.load = load;
            this.failed = failed;
            open = failed;
        } else if (failed && !this.failed) {
            // The same load, failed since (during a frame): shown once, as a new failure would be.
            this.failed = true;
            open = true;
        }
        return open;
    }

    /** The bar was clicked. */
    public void toggle() {
        open = !open;
    }
}
