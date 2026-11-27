package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The -Dafterglow.weatherLog line. */
class WeatherLogTest {

    @Test
    void lineNamesTheTypes() throws Exception {
        CustomUniforms u = WeatherPlanTest.probe(Map.of("WEATHER_LOCK", "5", "WEATHER_VARIETY", "2"), "");
        FrameState state = WeatherPlanTest.state(3L * 24000 + 7000, 0f, 0.05f, null, GameValues.NONE);
        Optional<String> line = WeatherLog.line(u, u.evaluate(state), state);
        assertTrue(line.isPresent());
        assertTrue(line.get().startsWith("weather day=3 time=7000 old=Building new=Building blend=1.000 fog=1.300"),
            line.get());
    }

    @Test
    void noLineWithoutWeather() {
        CustomUniforms none = CustomUniforms.none();
        FrameState state = WeatherPlanTest.state(0, 0f, 0.05f, null, GameValues.NONE);
        assertEquals(Optional.empty(), WeatherLog.line(none, none.evaluate(state), state));
    }
}
