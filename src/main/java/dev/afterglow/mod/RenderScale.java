package dev.afterglow.mod;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;

/**
 * The level drawn smaller than the window: between begin and end the game's main render target is a scaled copy of
 * the window's (see GameRendererMixin), so everything the game and Afterglow draw for the level is drawn at the scale;
 * the pack's final program (or a stretch copy) then writes the window's own target.
 */
public final class RenderScale {
    private static TextureTarget scaled;
    private static RenderTarget window;
    private static boolean active;

    private RenderScale() {}

    /** Starts drawing the level at scale x the window's size; scale 1.0 or more does nothing. */
    public static void begin(RenderTarget windowTarget, double scale) {
        if (scale >= 1.0 || windowTarget.width <= 0 || windowTarget.height <= 0) {
            return;
        }
        int w = Math.max(1, (int) Math.round(windowTarget.width * scale));
        int h = Math.max(1, (int) Math.round(windowTarget.height * scale));
        if (scaled == null) {
            scaled = new TextureTarget("afterglow scaled level", w, h, windowTarget.getColorTexture().getFormat(),
                windowTarget.getDepthTexture().getFormat());
        } else if (scaled.width != w || scaled.height != h) {
            scaled.resize(w, h);
        }
        window = windowTarget;
        active = true;
    }

    public static void end() {
        active = false;
        window = null;
    }

    public static boolean active() {
        return active;
    }

    /** The scaled target while active; otherwise null. */
    public static RenderTarget target() {
        return active ? scaled : null;
    }

    /** target, or the scaled target in its place when target is the window's and the level is drawn scaled. */
    public static RenderTarget swap(RenderTarget target) {
        return active && target == window ? scaled : target;
    }

    private static TextureTarget scaledHud;

    /** The game's 3D HUD target, or a scaled one of its formats in its place while the level is drawn scaled. */
    public static RenderTarget swapHud(RenderTarget hud) {
        if (!active || hud == null || hud.getDepthTexture() == null) {
            return hud;
        }
        if (scaledHud == null) {
            scaledHud = new TextureTarget("afterglow scaled 3D HUD", scaled.width, scaled.height,
                hud.getColorTexture() != null ? hud.getColorTexture().getFormat() : window.getColorTexture().getFormat(),
                hud.getDepthTexture().getFormat());
        } else if (scaledHud.width != scaled.width || scaledHud.height != scaled.height) {
            scaledHud.resize(scaled.width, scaled.height);
        }
        return scaledHud;
    }

    /** The window's own target while active; otherwise null. */
    public static RenderTarget window() {
        return active ? window : null;
    }
}
