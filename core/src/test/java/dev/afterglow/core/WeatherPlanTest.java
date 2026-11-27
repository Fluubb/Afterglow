package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** The built-in pack's dynamic weather: the day plan, its type table, the front and the options. */
class WeatherPlanTest {

    /** One frame of the pinned list: the absolute dayTime and the game's rain. */
    record Frame(long dayTime, float rain) {}

    /** worldDay {0, 1, 7, 365, 2000000} x worldTime {0, 3000, 6000, 12500, 18000, 23500} x rain {0, 1}. */
    static final List<Frame> FRAMES = frames();

    private static List<Frame> frames() {
        List<Frame> frames = new ArrayList<>();
        for (long day : new long[] {0, 1, 7, 365, 2000000}) {
            for (long time : new long[] {0, 3000, 6000, 12500, 18000, 23500}) {
                for (float rain : new float[] {0f, 1f}) {
                    frames.add(new Frame(day * 24000 + time, rain));
                }
            }
        }
        return List.copyOf(frames);
    }

    /** A frame's state at dayTime with this rain and thunder, following previous (null for the first). */
    static FrameState state(long dayTime, float rain, float frameTime, FrameState previous, GameValues game) {
        Matrix4f projection = new Matrix4f().perspective(1.2f, 16f / 9f, 0.05f, 256f, true);
        return FrameStates.compute(new FrameInputs(1920, 1080, projection, true, new Matrix4f(), new Vector3f(1, 70, 3),
            256f, dayTime, rain, 0, 10, frameTime, 5f, 0f, 100f, null, 0, 240, 0.5f, 192f, null, new Matrix4f(), game),
            previous);
    }

    /** The pool after 200 frames of 0.05 s held at one frame of the list, from a fresh parse with these options. */
    static float[] settled(CustomUniforms uniforms, Frame frame, double... live) {
        FrameState state = null;
        float[] pool = null;
        for (int i = 0; i < 200; i++) {
            state = state(frame.dayTime(), frame.rain(), 0.05f, state, GameValues.NONE);
            pool = live.length == 0 ? uniforms.evaluate(state) : uniforms.evaluate(state, live);
        }
        return pool;
    }

    static String key(int frame, String name) {
        return frame + " " + name;
    }

    /** The values pinned at f3ffd10, by frame index and uniform name, as raw float bits. */
    static Map<String, int[]> today() throws IOException {
        Map<String, int[]> values = new LinkedHashMap<>();
        try (InputStream in = WeatherPlanTest.class.getResourceAsStream("/weather/pool-f3ffd10.txt")) {
            assertNotNull(in, "the pinned pool is a test resource");
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank()) {
                    continue;
                }
                String[] f = line.trim().split(" ");
                int[] bits = new int[4];
                for (int c = 0; c < 4; c++) {
                    bits[c] = Integer.parseUnsignedInt(f[2 + c], 16);
                }
                values.put(key(Integer.parseInt(f[0]), f[1]), bits);
            }
        }
        return values;
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AFTERGLOW_WEATHER_RECORD", matches = "true")
    void recordToday() throws Exception {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < FRAMES.size(); i++) {
            CustomUniforms uniforms = UnderwaterStylesTest.uniforms(Map.of(), List.of());
            float[] pool = settled(uniforms, FRAMES.get(i));
            for (Map.Entry<String, Integer> slot : uniforms.slots().entrySet()) {
                out.append(i).append(' ').append(slot.getKey());
                for (int c = 0; c < 4; c++) {
                    out.append(' ').append(Integer.toHexString(Float.floatToRawIntBits(pool[slot.getValue() * 4 + c])));
                }
                out.append('\n');
            }
        }
        Path file = Path.of("build/pool-f3ffd10.txt");
        Files.writeString(file, out.toString());
        System.out.println("wrote " + file.toAbsolutePath());
    }
}
