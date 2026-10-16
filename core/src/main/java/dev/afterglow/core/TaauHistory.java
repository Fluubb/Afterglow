package dev.afterglow.core;

/**
 * When TAAU's history no longer shows what is on screen: then the next frame is drawn from the current picture alone.
 * frame is the frame counter, which goes up by one for each frame Afterglow draws; a gap means a frame was not resolved.
 */
public final class TaauHistory {
    /** How much of each pixel comes from the history while it is valid. */
    public static final float WEIGHT = 0.9f;
    /** A camera move longer than this in one frame is a teleport, not motion. */
    public static final float JUMP = 16f;

    private TaauHistory() {}

    public record Frame(int frame, int outputWidth, int outputHeight, int renderWidth, int renderHeight, String dimension,
                        float x, float y, float z) {}

    public static boolean resets(Frame previous, Frame now) {
        if (previous == null || now.frame() != previous.frame() + 1) {
            return true;
        }
        if (now.outputWidth() != previous.outputWidth() || now.outputHeight() != previous.outputHeight()
                || now.renderWidth() != previous.renderWidth() || now.renderHeight() != previous.renderHeight()
                || !now.dimension().equals(previous.dimension())) {
            return true;
        }
        float dx = now.x() - previous.x();
        float dy = now.y() - previous.y();
        float dz = now.z() - previous.z();
        return dx * dx + dy * dy + dz * dz > JUMP * JUMP;
    }
}
