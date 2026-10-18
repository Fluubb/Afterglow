package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.SliderTracks.Track;
import java.util.List;
import org.junit.jupiter.api.Test;

class SliderTracksTest {
    private static final List<PackOptions.Option> OPTIONS = List.of(
        new PackOptions.Option("SHADOW_HUE", false, "210", List.of("0", "120", "240"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("WHITE_BALANCE", false, "0.0", List.of("-1.0", "0.0", "1.0"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("SUN_R", false, "1.0", List.of("0.0", "1.0", "2.0"), "shaders/lib/settings.glsl"));

    @Test
    void readsTheTracksOfOptionsThePackHas() {
        SliderTracks tracks = SliderTracks.parse("""
            # afterglow.track.SHADOW_HUE = hue
            #afterglow.track.WHITE_BALANCE=Warmth
            # afterglow.track.SUN_R = sparkles
            # afterglow.track.NOT_AN_OPTION = hue
            afterglow.track.SUN_R = red
            """, OPTIONS);
        assertEquals(Track.HUE, tracks.track("SHADOW_HUE"));
        assertEquals(Track.WARMTH, tracks.track("WHITE_BALANCE"));
        assertNull(tracks.track("SUN_R"), "an unknown kind, and a line that is not a comment, give a plain track");
        assertNull(tracks.track("NOT_AN_OPTION"));
        assertNull(SliderTracks.parse(null, OPTIONS).track("SHADOW_HUE"));
    }

    @Test
    void tracksShowTheColoursTheyMoveThrough() {
        assertEquals(0xFF0000, Track.HUE.color(0, 0));
        assertEquals(0x00FF00, Track.HUE.color(0.5, 120));
        assertEquals(0x0000FF, Track.HUE.color(1, 240));
        assertEquals(0xFFFFFF, Track.WARMTH.color(0.5, 0));
        int warm = Track.WARMTH.color(1, 1);
        assertTrue((warm >> 16 & 0xFF) > (warm & 0xFF), "warm is redder than it is blue");
        int cold = Track.WARMTH.color(0, -1);
        assertTrue((cold & 0xFF) > (cold >> 16 & 0xFF), "cold is bluer than it is red");
        assertEquals(0x202020, Track.RED.color(0, 0));
        assertEquals(0xFF3030, Track.RED.color(1, 2));
    }
}
