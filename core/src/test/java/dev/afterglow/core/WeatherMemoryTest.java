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
        + "uniform.float.wxAfterRainProbe=wxAfterRain";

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
        assertEquals(53, u.slots().size());
        assertEquals(List.of(), u.warnings());
    }
}
