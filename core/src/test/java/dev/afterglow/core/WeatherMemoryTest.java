package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The built-in pack's dynamic weather: the air's memory, what it changes, and the game's rain. */
class WeatherMemoryTest {

    /** A plains-like place: no named biome, mild, rain falls there. */
    static final GameValues PLAINS = new GameValues(0f, 0f, 0f, 0, 0, 0.8f, 1, 0, 0);
    /** The desert: hot, nothing falls. */
    static final GameValues DESERT = new GameValues(0f, 0f, 0f, 0, Integer.parseInt(BuiltinPackTest.macros().get("BIOME_DESERT")), 2.0f, 0, 0, 0);

    static final String MEMORY_PROBE = "uniform.vec4.wxMemoryProbe=vec4(wxMoistTarget, wxWarmTarget, wxDustTarget, wxNightTarget)\n"
        + "uniform.float.wxAfterRainProbe=wxAfterRain\n"
        + "uniform.vec2.wxCoverProbe=vec2(wxCoverAll, wxWisps)";

    /** A run of frames: the uniforms, the frame before, and the pool after the last. */
    static final class Run {
        final CustomUniforms uniforms;
        final GameValues game;
        double[] live;
        long dayTime;
        FrameState state;
        float[] pool;

        Run(CustomUniforms uniforms, GameValues game, long dayTime, double... live) {
            this.uniforms = uniforms;
            this.game = game;
            this.dayTime = dayTime;
            this.live = live;
        }

        /** seconds of real time in frames of frameTime, the day going on (20 ticks a second) unless frozen. */
        Run go(double seconds, float frameTime, float rain, boolean frozen) {
            for (double t = 0; t < seconds; t += frameTime) {
                if (!frozen && state != null) {
                    dayTime += Math.round(frameTime * 20);
                }
                state = WeatherPlanTest.state(dayTime, rain, frameTime, state, game);
                pool = live.length == 0 ? uniforms.evaluate(state) : uniforms.evaluate(state, live);
            }
            return this;
        }

        Run go(double seconds, float rain) {
            return go(seconds, 0.5f, rain, false);
        }

        float[] read(String name) {
            return UnderwaterStylesTest.read(uniforms, pool, name);
        }
    }

    static CustomUniforms memory(Map<String, String> options) throws Exception {
        return WeatherPlanTest.probe(options, MEMORY_PROBE);
    }

    @Test
    void memoryStartsAtItsTarget() throws Exception {
        for (GameValues game : List.of(PLAINS, DESERT)) {
            for (float rain : new float[] {0f, 1f}) {
                Run run = new Run(memory(Map.of("WEATHER_LOCK", "4", "WEATHER_VARIETY", "2")), game, 7000).go(0.05, rain);
                assertArrayEquals(run.read("wxMemoryProbe"), run.read("agAirMemory"), 1e-6f, "rain " + rain);
                assertEquals(0f, run.read("wxAfterRainProbe")[0]);
            }
        }
    }

    @Test
    void rainFillsMoistureInMinutes() throws Exception {
        Run run = new Run(memory(Map.of()), PLAINS, 6000).go(1, 0f);
        float dry = run.read("agAirMemory")[0];
        run.go(600, 1f);
        assertTrue(run.read("agAirMemory")[0] >= dry + 0.45f, "after ten minutes of rain " + run.read("agAirMemory")[0]);
        run.go(600, 0f);
        assertTrue(run.read("agAirMemory")[0] >= dry + 0.3f, "ten minutes after " + run.read("agAirMemory")[0]);
        assertTrue(run.read("wxAfterRainProbe")[0] > 0.2f, "just after rain " + run.read("wxAfterRainProbe")[0]);
    }

    @Test
    void dustFallsFastUnderRain() throws Exception {
        Run run = new Run(memory(Map.of()), DESERT, 6000).go(1, 0f);
        float dusty = run.read("agAirMemory")[2];
        assertTrue(dusty > 0.9f, "the desert is dusty " + dusty);
        run.go(180, 1f);
        assertTrue(run.read("agAirMemory")[2] <= 0.6f * dusty, "after three minutes of rain " + run.read("agAirMemory")[2]);
    }

    @Test
    void nightClearnessHoldsThroughTheDay() throws Exception {
        // A clear night, then the day turns overcast: the morning still remembers the clear night.
        CustomUniforms u = UnderwaterStylesTest.uniforms(Map.of(), List.of("WEATHER_LOCK", "WEATHER_VARIETY"));
        Run clear = new Run(u, PLAINS, 13000, 1, 2).go(500, 0f);
        float night = clear.read("agAirMemory")[3];
        assertTrue(night > 0.99f, "clear night " + night);
        clear.live = new double[] {7, 2};
        clear.go(300, 0f);
        assertTrue(clear.state.worldTime() >= 0 && clear.state.worldTime() < 12000, "day " + clear.state.worldTime());
        assertEquals(night, clear.read("agAirMemory")[3], 1e-3f, "held through the day");
        // An overcast night forgets the clear sky it began with.
        CustomUniforms v = UnderwaterStylesTest.uniforms(Map.of(), List.of("WEATHER_LOCK", "WEATHER_VARIETY"));
        Run cloudy = new Run(v, PLAINS, 12900, 1, 2).go(5, 0f);
        cloudy.live = new double[] {7, 2};
        cloudy.go(500, 0f);
        assertTrue(cloudy.read("agAirMemory")[3] < 0.5f, "cloudy night " + cloudy.read("agAirMemory")[3]);
    }

    @Test
    void staysWithinTheUniformBudget() throws Exception {
        CustomUniforms u = UnderwaterStylesTest.uniforms(Map.of(), List.of());
        assertTrue(u.slots().containsKey("agAirMemory"));
        assertEquals(58, u.slots().size());
        assertEquals(List.of(), u.warnings());
    }

    @Test
    void afterRainTheAirIsClearer() throws Exception {
        Run run = new Run(memory(Map.of("WEATHER_LOCK", "2", "WEATHER_VARIETY", "2")), PLAINS, 6000).go(5, 1f, 0f, true);
        float fogBefore = run.read("agFogDensity")[0];
        float shaftsBefore = run.read("agAirMix")[0];
        run.go(600, 1f, 1f, true).go(300, 1f, 0f, true);
        assertTrue(run.read("agFogDensity")[0] < 0.8f * fogBefore, run.read("agFogDensity")[0] + " against " + fogBefore);
        assertTrue(run.read("agAirMix")[0] > 1.2f * shaftsBefore, run.read("agAirMix")[0] + " against " + shaftsBefore);
        // and the sky a deeper blue (agSkyWeather.y), none of which a dry Fair day has.
        assertTrue(run.read("agSkyWeather")[1] > 0.3f, String.valueOf(run.read("agSkyWeather")[1]));
    }

    @Test
    void rainClosesTheHighCloud() throws Exception {
        Run run = new Run(memory(Map.of("WEATHER_LOCK", "3", "WEATHER_VARIETY", "2", "CLOUDS", "4")), PLAINS, 6000)
            .go(5, 1f, 0f, true);
        float before = run.read("agHighCloud")[0];
        run.go(120, 1f, 1f, true);
        assertTrue(before >= 0.5f && run.read("agHighCloud")[0] < 0.2f * before,
            run.read("agHighCloud")[0] + " against " + before);
    }

    @Test
    void aDryDayHasNoDeepSky() throws Exception {
        Run run = new Run(memory(Map.of("WEATHER_LOCK", "2", "WEATHER_VARIETY", "2")), PLAINS, 6000).go(600, 1f, 0f, true);
        assertEquals(0f, run.read("agSkyWeather")[1]);
    }

    @Test
    void aClearCalmNightBringsDawnMist() throws Exception {
        // The same clear dawn, after a clear night and after an overcast one that cleared at 05:00.
        List<String> live = List.of("WEATHER_LOCK", "WEATHER_VARIETY");
        Run clear = new Run(UnderwaterStylesTest.uniforms(Map.of(), live), PLAINS, 18000, 1, 2).go(275, 0f);
        Run cloudy = new Run(UnderwaterStylesTest.uniforms(Map.of(), live), PLAINS, 18000, 7, 2).go(250, 0f);
        cloudy.live = new double[] {1, 2};
        cloudy.go(25, 0f);
        assertEquals(clear.state.worldTime(), cloudy.state.worldTime());
        assertTrue(clear.read("agTwilight2")[0] >= 1.3f * cloudy.read("agTwilight2")[0],
            clear.read("agTwilight2")[0] + " against " + cloudy.read("agTwilight2")[0]);
    }

    @Test
    void varietyOffIgnoresTheMemory() throws Exception {
        for (GameValues game : List.of(PLAINS, DESERT)) {
            Run run = new Run(memory(Map.of("WEATHER_VARIETY", "0")), game, 4000).go(600, 1f).go(300, 0f);
            assertArrayEquals(new float[] {1, 1, 1, 1}, run.read("agAirMix"), "shafts, coverage");
            assertEquals(0.25f, run.read("agFogDensity")[0]);
            assertEquals(1f, run.read("agTwilight2")[0]);
            assertEquals(0.5f, run.read("agTwilight2")[2]);
            assertEquals(1f, run.read("agCumulus")[1]);
            assertEquals(1f, run.read("agCloudMix")[0]);
            assertEquals(1f, run.read("agCloudMix")[1]);
            assertEquals(1f, run.read("agWisps")[0]);
            assertEquals(1f, run.read("agWeather")[3]);
        }
    }

    @Test
    void frozenTimeHoldsTheTypeButNotTheRain() throws Exception {
        Run run = new Run(memory(Map.of("WEATHER_VARIETY", "2")), PLAINS, 5L * 24000 + 5000).go(2, 1f, 0f, true);
        float[] weather = java.util.Arrays.copyOf(run.read("agWeather"), 3);
        float moist = run.read("agAirMemory")[0];
        run.go(1800, 1f, 0f, true);
        assertArrayEquals(weather, java.util.Arrays.copyOf(run.read("agWeather"), 3), "types and blend");
        run.go(600, 1f, 1f, true);
        assertArrayEquals(weather, java.util.Arrays.copyOf(run.read("agWeather"), 3), "types and blend");
        assertTrue(run.read("agAirMemory")[0] > moist + 0.3f);
    }

    @Test
    void rainOverClearClosesTheSkyWithinAMinute() throws Exception {
        for (String variety : List.of("1", "2")) {
            Run run = new Run(memory(Map.of("WEATHER_LOCK", "1", "WEATHER_VARIETY", variety)), PLAINS, 6000).go(5, 1f, 0f, true);
            assertTrue(run.read("agAirMix")[1] < 0.6f, "a clear day " + run.read("agAirMix")[1]);
            run.go(60, 0.5f, 1f, true);
            assertTrue(run.read("agAirMix")[1] >= 1.3f, "variety " + variety + ": " + run.read("agAirMix")[1]);
        }
    }

    @Test
    void rainOverOvercastChangesLittle() throws Exception {
        Run run = new Run(memory(Map.of("WEATHER_LOCK", "7", "WEATHER_VARIETY", "2")), PLAINS, 6000).go(5, 1f, 0f, true);
        float before = run.read("agAirMix")[1];
        run.go(120, 0.5f, 1f, true);
        assertEquals(before, run.read("agAirMix")[1], 0.1f);
    }

    @Test
    void theSkyBreaksOverMinutesAfterRain() throws Exception {
        Run run = new Run(memory(Map.of("WEATHER_LOCK", "1", "WEATHER_VARIETY", "2")), PLAINS, 6000).go(5, 1f, 0f, true);
        float wispsBefore = run.read("agWisps")[0];
        run.go(600, 1f, 1f, true).go(30, 0.5f, 0f, true);
        assertTrue(run.read("agAirMix")[1] >= 1.1f, "30 s after the rain " + run.read("agAirMix")[1]);
        run.go(90, 0.5f, 0f, true);
        assertTrue(run.read("agWisps")[0] > 1.2f * wispsBefore, "the breaking edges fray " + run.read("agWisps")[0]);
        run.go(480, 1f, 0f, true);
        float[] lean = run.read("wxCoverProbe");
        assertEquals(lean[0], run.read("agAirMix")[1], 0.02f, "ten minutes after, only the after-rain lean is left");
        assertEquals(lean[1], run.read("agWisps")[0], 0.02f);
    }

    @Test
    void memoryReloadDuringRainDoesNotShowClear() throws Exception {
        Run run = new Run(memory(Map.of("WEATHER_LOCK", "1", "WEATHER_VARIETY", "2")), PLAINS, 6000).go(0.05, 1f);
        assertTrue(run.read("agAirMix")[1] >= 1.3f, "first frame " + run.read("agAirMix")[1]);
    }

    @Test
    void theFrontFollowsTheRain() throws Exception {
        // Halfway through each change of the first days, in a minute of full rain: the sky is closed all round.
        CustomUniforms probeU = WeatherPlanTest.probe(Map.of("WEATHER_VARIETY", "2"), WeatherPlanTest.PLAN_PROBE);
        int checked = 0;
        for (long d = 0; d < 12; d++) {
            float[] plan = UnderwaterStylesTest.read(probeU, WeatherPlanTest.at(probeU, d * 24000 + 12000, 0f), "wxProbe");
            long half = d * 24000 + Math.round(plan[0] + plan[1] / 2);
            Run run = new Run(memory(Map.of("WEATHER_VARIETY", "2")), PLAINS, half).go(5, 1f, 0f, true).go(60, 0.5f, 1f, true);
            float[] front = run.read("agWeatherFront");
            if (front[0] == front[1]) {
                continue;
            }
            checked++;
            float[] types = run.read("agWeather");
            boolean deck = types[0] >= 7 || types[1] >= 7;
            for (double place : WeatherPlanTest.PLACES) {
                double cover = WeatherPlanTest.coverAt(run.uniforms, run.pool, place);
                if (deck) {
                    // An overcast or unsettled side keeps its own coverage in rain (its low deck greys the sky).
                    assertTrue(cover >= 0.49, "day " + d + " at " + place + ": " + cover);
                } else {
                    assertEquals(1.0, WeatherPlanTest.frontCover(front, place), 0.05, "day " + d + " at " + place);
                }
            }
        }
        assertTrue(checked > 3, checked + " changes checked");
    }
}
