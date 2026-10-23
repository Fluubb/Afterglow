package dev.afterglow.mod;

import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Optional screenshots taken by the game itself, for checking a pack without a person at the keyboard or a
 * visible window. -Dafterglow.screenshotAfter=SECONDS saves screenshots/afterglow-auto-NAME.png that many
 * seconds after the first level frame; NAME comes from -Dafterglow.screenshotName (default "shot").
 * With -Dafterglow.screenshotCompare=true the pack is then switched off for the rest of the session and
 * afterglow-auto-NAME-off.png is saved two seconds later: the same view with and without the pack.
 */
final class AutoScreenshot {
    private static final double AFTER_SECONDS = parse(System.getProperty("afterglow.screenshotAfter"));
    static final boolean ENABLED = AFTER_SECONDS > 0;
    private static final boolean COMPARE = Boolean.getBoolean("afterglow.screenshotCompare");
    private static final float SPIN = Float.parseFloat(System.getProperty("afterglow.testSpin", "0"));
    /**
     * -Dafterglow.testMove=BLOCKS_PER_SECOND moves the player along the view at that speed from when the
     * screenshotLater commands run until the last picture (best in spectator mode): for checking trails while moving.
     */
    private static final double MOVE = parse(System.getProperty("afterglow.testMove", "0"));
    private long lastMoveNanos;
    private static final double COMPARE_DELAY_SECONDS = 2;
    /**
     * The picture is a quarter of the window in each direction: enough to judge, small enough to read back.
     * -Dafterglow.screenshotDownscale=1 keeps it full size, for small details.
     */
    private static final int DOWNSCALE = Math.max(1, (int) parse(System.getProperty("afterglow.screenshotDownscale", "4")));

    /**
     * -Dafterglow.screenshotLater="cmd;cmd" runs commands -Dafterglow.screenshotLaterSeconds (default 1) before the
     * picture, once the level has long been drawn: for checking how soon a change shows, such as a light placed.
     */
    private static final double LATER_SECONDS = parse(System.getProperty("afterglow.screenshotLaterSeconds", "1"));
    /**
     * -Dafterglow.screenshotBurst=N saves N pictures on N frames in a row (the first as usual, the rest as
     * afterglow-auto-NAME-bK.png), for judging flicker and crawl where a window capture sees nothing. Not with compare.
     */
    private static final int BURST = COMPARE ? 1 : Math.max(1, Integer.getInteger("afterglow.screenshotBurst", 1));
    private boolean laterRun;
    private long firstFrameNanos;
    private long firstShotNanos;
    private int taken;

    private static double parse(String value) {
        try {
            return value == null ? 0 : Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Called once per level frame, after the pack's programs have run. Returns true on the one frame after which
     * the caller should switch the pack off for the comparison picture.
     */
    boolean frame(Path gameDir) {
        // -Dafterglow.testSpin=DEGREES turns the player that far to the right every frame: for checking ghosting.
        if (SPIN != 0f && Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.setYRot(Minecraft.getInstance().player.getYRot() + SPIN);
        }
        if (taken == 2 && COMPARE || !COMPARE && taken >= BURST) {
            return false;
        }
        long now = System.nanoTime();
        var player = Minecraft.getInstance().player;
        if (MOVE != 0 && laterRun && player != null) {
            if (lastMoveNanos != 0) {
                player.setPos(player.position().add(player.getLookAngle().scale(MOVE * (now - lastMoveNanos) / 1.0e9)));
            }
            lastMoveNanos = now;
        }
        if (firstFrameNanos == 0) {
            firstFrameNanos = now;
            // -Dafterglow.screenshotPitch=DEGREES turns the player's head first (negative looks up), to get sky
            // or ground into the picture when nobody is there to move the mouse.
            String pitch = System.getProperty("afterglow.screenshotPitch");
            if (pitch != null && Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.setXRot((float) parse(pitch));
            }
            // -Dafterglow.screenshotTurn=DEGREES turns the player that far to the right of where they were looking.
            String turn = System.getProperty("afterglow.screenshotTurn");
            if (turn != null && Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.setYRot(Minecraft.getInstance().player.getYRot() + (float) parse(turn));
            }
            // -Dafterglow.screenshotCamera=back|front|first switches the point of view for the picture.
            String camera = System.getProperty("afterglow.screenshotCamera");
            if (camera != null) {
                Minecraft.getInstance().options.setCameraType(switch (camera) {
                    case "back" -> net.minecraft.client.CameraType.THIRD_PERSON_BACK;
                    case "front" -> net.minecraft.client.CameraType.THIRD_PERSON_FRONT;
                    default -> net.minecraft.client.CameraType.FIRST_PERSON;
                });
            }
            // -Dafterglow.screenshotCommand="time set midnight" runs a command as the player; the world must allow
            // cheats. Several commands are separated by semicolons.
            run(System.getProperty("afterglow.screenshotCommand"));
        }
        String name = System.getProperty("afterglow.screenshotName", "shot");
        if (taken == 0) {
            double since = (now - firstFrameNanos) / 1.0e9;
            if (!laterRun && since >= AFTER_SECONDS - LATER_SECONDS) {
                laterRun = true;
                run(System.getProperty("afterglow.screenshotLater"));
            }
            if (since < AFTER_SECONDS) {
                return false;
            }
            taken = 1;
            firstShotNanos = now;
            grab(gameDir, "afterglow-auto-" + name + ".png");
            if (!COMPARE && BURST == 1) {
                run(System.getProperty("afterglow.screenshotCleanup"));
            }
            return COMPARE;
        }
        if (!COMPARE) {
            grab(gameDir, "afterglow-auto-" + name + "-b" + taken + ".png");
            if (++taken == BURST) {
                run(System.getProperty("afterglow.screenshotCleanup"));
            }
            return false;
        }
        if ((now - firstShotNanos) / 1.0e9 >= COMPARE_DELAY_SECONDS) {
            taken = 2;
            grab(gameDir, "afterglow-auto-" + name + "-off.png");
            run(System.getProperty("afterglow.screenshotCleanup"));
        }
        return false;
    }

    /**
     * Runs commands as the player, separated by semicolons; the world must allow cheats.
     * -Dafterglow.screenshotCleanup holds those to run after the last picture, to undo what screenshotCommand did.
     */
    private static void run(String commands) {
        if (commands == null || Minecraft.getInstance().player == null) {
            return;
        }
        for (String part : commands.split(";")) {
            if (!part.isBlank()) {
                Minecraft.getInstance().player.connection.sendCommand(part.trim());
            }
        }
    }

    private static void grab(Path gameDir, String file) {
        try {
            // Inside a scaled level the game's target is the scaled one; the picture is of the window.
            var target = RenderScale.active() ? RenderScale.window() : Minecraft.getInstance().gameRenderer.mainRenderTarget();
            // The game refuses a size the factor does not divide: a window of an odd size is saved whole.
            int downscale = target.width % DOWNSCALE == 0 && target.height % DOWNSCALE == 0 ? DOWNSCALE : 1;
            AfterglowMod.LOGGER.info("Automatic screenshot of {}x{} at 1/{}", target.width, target.height, downscale);
            Screenshot.grab(gameDir.toFile(), file, target, downscale,
                message -> AfterglowMod.LOGGER.info("Automatic screenshot: {}", message.getString()));
        } catch (RuntimeException e) {
            AfterglowMod.LOGGER.warn("Automatic screenshot failed", e);
        }
    }
}
