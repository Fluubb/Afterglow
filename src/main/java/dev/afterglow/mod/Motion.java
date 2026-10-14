package dev.afterglow.mod;

import net.minecraft.util.Util;

/**
 * A number that eases towards where it is told to be, at the same pace whatever the frame rate: the movement of
 * Afterglow's screens. Also the curves and colour mixing those movements need.
 */
final class Motion {
    private final float rate;
    private float value;
    private float target;
    private long last = -1;

    /** rate is how quickly it closes the distance, per second: about 3 / rate seconds to get most of the way. */
    Motion(float value, float rate) {
        this.value = value;
        this.target = value;
        this.rate = rate;
    }

    void set(float target) {
        this.target = target;
    }

    void set(boolean on) {
        set(on ? 1 : 0);
    }

    /** Jumps there at once. */
    void snap(float value) {
        this.value = value;
        this.target = value;
    }

    float target() {
        return target;
    }

    float get() {
        long now = Util.getMillis();
        if (last >= 0 && value != target) {
            float seconds = Math.min(0.1f, (now - last) / 1000f);
            value += (target - value) * (1 - (float) Math.exp(-rate * seconds));
            if (Math.abs(target - value) < 0.002f) {
                value = target;
            }
        }
        last = now;
        return value;
    }

    /** How far through a span of millis that started at start it is, from 0 to 1, slowing towards the end. */
    static float easeOut(long start, long delay, long span) {
        float t = Math.clamp((Util.getMillis() - start - delay) / (float) span, 0f, 1f);
        float rest = 1 - t;
        return 1 - rest * rest * rest;
    }

    /** Between two colours, alpha included. */
    static int mix(int a, int b, float t) {
        return channel(a, b, 24, t) << 24 | channel(a, b, 16, t) << 16 | channel(a, b, 8, t) << 8 | channel(a, b, 0, t);
    }

    private static int channel(int a, int b, int shift, float t) {
        return Math.round(((a >>> shift) & 0xFF) * (1 - t) + ((b >>> shift) & 0xFF) * t);
    }

    /** The colour with its alpha scaled. */
    static int fade(int colour, float alpha) {
        return Math.round(((colour >>> 24) & 0xFF) * Math.clamp(alpha, 0f, 1f)) << 24 | colour & 0xFFFFFF;
    }
}
