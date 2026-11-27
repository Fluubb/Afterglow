package dev.afterglow.core;

import java.util.Locale;
import java.util.Optional;

/**
 * The line -Dafterglow.weatherLog prints: the built-in pack's day of weather as its custom uniforms hold it (agWeather:
 * the type the sky comes from and goes to, how far the change has gone, the scale on the haze) and, where the pack
 * keeps one, the air's memory (agAirMemory: moisture, warmth, dust, how clear the night was).
 */
public final class WeatherLog {
    /** The types by number, as Weather Lock's values. */
    private static final String[] TYPES = {"none", "Clear", "Fair", "High fluff", "Hazy", "Building", "Grey sheet",
        "Overcast", "Unsettled"};

    private WeatherLog() {
    }

    /** Empty when the pack has no agWeather. */
    public static Optional<String> line(CustomUniforms uniforms, float[] pool, FrameState state) {
        Integer weather = uniforms.slots().get("agWeather");
        if (weather == null) {
            return Optional.empty();
        }
        int w = weather * 4;
        StringBuilder line = new StringBuilder(String.format(Locale.ROOT,
            "weather day=%d time=%d old=%s new=%s blend=%.3f fog=%.3f", state.worldDay(), state.worldTime(),
            type(pool[w]), type(pool[w + 1]), pool[w + 2], pool[w + 3]));
        Integer memory = uniforms.slots().get("agAirMemory");
        if (memory != null) {
            int m = memory * 4;
            line.append(String.format(Locale.ROOT, " moisture=%.3f warmth=%.3f dust=%.3f night=%.3f", pool[m],
                pool[m + 1], pool[m + 2], pool[m + 3]));
        }
        return Optional.of(line.toString());
    }

    private static String type(float value) {
        int k = Math.round(value);
        return k >= 0 && k < TYPES.length ? TYPES[k] : String.valueOf(value);
    }
}
