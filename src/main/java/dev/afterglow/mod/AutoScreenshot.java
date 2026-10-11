package dev.afterglow.mod;

import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Optional screenshot taken by the game itself, for checking a pack without a person at the keyboard or a
 * visible window. -Dafterglow.screenshotAfter=SECONDS saves screenshots/afterglow-auto-NAME.png that many
 * seconds after the first level frame; NAME comes from -Dafterglow.screenshotName (default "shot").
 */
final class AutoScreenshot {
    private static final double AFTER_SECONDS = parse(System.getProperty("afterglow.screenshotAfter"));
    static final boolean ENABLED = AFTER_SECONDS > 0;
    /** The picture is a quarter of the window in each direction: enough to judge, small enough to read back. */
    private static final int DOWNSCALE = 4;

    private long firstFrameNanos;
    private boolean taken;

    private static double parse(String value) {
        try {
            return value == null ? 0 : Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Called once per level frame, after the pack's programs have run. */
    void frame(Path gameDir) {
        if (taken) {
            return;
        }
        long now = System.nanoTime();
        if (firstFrameNanos == 0) {
            firstFrameNanos = now;
        }
        if ((now - firstFrameNanos) / 1.0e9 < AFTER_SECONDS) {
            return;
        }
        taken = true;
        String name = "afterglow-auto-" + System.getProperty("afterglow.screenshotName", "shot") + ".png";
        try {
            Screenshot.grab(gameDir.toFile(), name, Minecraft.getInstance().gameRenderer.mainRenderTarget(), DOWNSCALE,
                message -> AfterglowMod.LOGGER.info("Automatic screenshot: {}", message.getString()));
        } catch (RuntimeException e) {
            AfterglowMod.LOGGER.warn("Automatic screenshot failed", e);
        }
    }
}
