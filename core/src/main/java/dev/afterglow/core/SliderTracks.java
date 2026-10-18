package dev.afterglow.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a pack's sliders show along their track, so a colour option shows the colours it moves through. Declared on
 * comment lines of shaders.properties, which other loaders ignore: {@code # afterglow.track.NAME = hue}. An option
 * with no line, or a kind not known here, has a plain track.
 */
public final class SliderTracks {
    /** The kinds of track, each a colour for a place along the slider and the option's value there. */
    public enum Track {
        /** The value is a hue in degrees: the colour wheel. */
        HUE,
        /** From -1 to 1: cold blue through white to warm orange. */
        WARMTH,
        /** From -1 to 1: green through white to magenta. */
        TINT,
        /** From 0 to 2: how much red, green or blue, from none to twice the usual. */
        RED, GREEN, BLUE,
        /** From dark to light along the slider. */
        LIGHT,
        /** From grey to full colour along the slider. */
        COLOUR;

        /** The colour as 0xRRGGBB at a place along the slider (0 to 1) where the option's value is value. */
        public int color(double along, double value) {
            return switch (this) {
                case HUE -> hue(value);
                case WARMTH -> value < 0 ? mix(0xFFFFFF, 0x4C86FF, -value) : mix(0xFFFFFF, 0xFF9A3C, value);
                case TINT -> value < 0 ? mix(0xFFFFFF, 0x46C85A, -value) : mix(0xFFFFFF, 0xD552D5, value);
                case RED -> mix(0x202020, 0xFF3030, value / 2);
                case GREEN -> mix(0x202020, 0x30E040, value / 2);
                case BLUE -> mix(0x202020, 0x3C64FF, value / 2);
                case LIGHT -> mix(0x101010, 0xF4F4F4, along);
                case COLOUR -> mix(0x8A8A8A, 0xFF5A2E, along);
            };
        }

        private static int hue(double degrees) {
            double h = ((degrees % 360) + 360) % 360 / 60.0;
            double r = clamp(Math.abs(h - 3) - 1);
            double g = clamp(2 - Math.abs(h - 2));
            double b = clamp(2 - Math.abs(h - 4));
            return channel(r) << 16 | channel(g) << 8 | channel(b);
        }

        private static int mix(int from, int to, double t) {
            t = clamp(t);
            int r = (int) Math.round(((from >> 16) & 0xFF) * (1 - t) + ((to >> 16) & 0xFF) * t);
            int g = (int) Math.round(((from >> 8) & 0xFF) * (1 - t) + ((to >> 8) & 0xFF) * t);
            int b = (int) Math.round((from & 0xFF) * (1 - t) + (to & 0xFF) * t);
            return r << 16 | g << 8 | b;
        }

        private static double clamp(double v) {
            return Math.max(0, Math.min(1, v));
        }

        private static int channel(double v) {
            return (int) Math.round(clamp(v) * 255);
        }
    }

    public static final SliderTracks NONE = new SliderTracks(Map.of());

    private static final Pattern LINE = Pattern.compile("^#\\s*afterglow\\.track\\.(\\w+)\\s*=\\s*(\\w+)\\s*$");

    private final Map<String, Track> tracks;

    private SliderTracks(Map<String, Track> tracks) {
        this.tracks = tracks;
    }

    public static SliderTracks parse(String properties, List<PackOptions.Option> options) {
        if (properties == null) {
            return NONE;
        }
        Map<String, Track> tracks = new HashMap<>();
        for (String line : properties.replace("\r\n", "\n").split("\n")) {
            Matcher m = LINE.matcher(line.strip());
            if (!m.matches() || options.stream().noneMatch(o -> o.name().equals(m.group(1)))) {
                continue;
            }
            for (Track track : Track.values()) {
                if (track.name().equalsIgnoreCase(m.group(2))) {
                    tracks.put(m.group(1), track);
                }
            }
        }
        return new SliderTracks(Map.copyOf(tracks));
    }

    /** The option's track, or null for a plain one. */
    public Track track(String option) {
        return tracks.get(option);
    }
}
