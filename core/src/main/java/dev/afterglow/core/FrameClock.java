package dev.afterglow.core;

/**
 * frameTimeCounter: the seconds a pack animates with (waving water, drifting clouds, slanting rain). It stands
 * still while the game is paused, as everything the game animates itself does, and wraps every hour.
 */
public final class FrameClock {
    public static final double WRAP_SECONDS = 3600.0;

    private double seconds;

    /** Adds one frame's time unless the game is paused, and returns the counter. */
    public float advance(double frameSeconds, boolean paused) {
        if (!paused && frameSeconds > 0) {
            seconds = (seconds + frameSeconds) % WRAP_SECONDS;
        }
        return (float) seconds;
    }
}
