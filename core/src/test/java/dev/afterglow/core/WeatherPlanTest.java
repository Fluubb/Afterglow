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

    /** The pack's custom uniforms with these options, and extra lines after the pack's own (probes of its variables). */
    static CustomUniforms probe(Map<String, String> options, String extra) throws Exception {
        PackOptions packOptions = BuiltinPackTest.options();
        Map<String, String> macros = new LinkedHashMap<>(BuiltinPackTest.macros());
        macros.putAll(packOptions.macroValues(options));
        String properties = Preprocessor.process(BuiltinPackTest.properties(), new MacroTable(macros), "shaders.properties").text();
        CustomUniforms uniforms = CustomUniforms.parse(properties + "\n" + extra + "\n", macros, List.of());
        assertEquals(List.of(), uniforms.warnings());
        return uniforms;
    }

    /** The day plan's own variables: x the arrival tick, y how long the change takes, z the regime's day, w progress. */
    static final String PLAN_PROBE = "uniform.vec4.wxProbe=vec4(wxArrive, wxLength, wxR, wxProgress)";

    /** The pool at absolute dayTime with this rain, a single frame. */
    static float[] at(CustomUniforms u, long dayTime, float rain) {
        return u.evaluate(state(dayTime, rain, 0.05f, null, GameValues.NONE));
    }

    static float[] weather(CustomUniforms u, long dayTime) {
        return UnderwaterStylesTest.read(u, at(u, dayTime, 0f), "agWeather");
    }

    /** F(day) as the pool reports it: agWeather.y at day * 24000 + 20000 (every arrival is done by then). */
    static int typeOf(CustomUniforms u, long day) {
        return Math.round(weather(u, day * 24000 + 20000)[1]);
    }

    static int[] types(CustomUniforms u, int days) {
        int[] types = new int[days];
        for (int d = 0; d < days; d++) {
            types[d] = typeOf(u, d);
        }
        return types;
    }

    static CustomUniforms plan(String... options) throws Exception {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < options.length; i += 2) {
            map.put(options[i], options[i + 1]);
        }
        return probe(map, PLAN_PROBE);
    }

    @Test
    void worldDayAndWorldTimeAreReadable() {
        CustomUniforms u = CustomUniforms.parse("uniform.vec2.t=vec2(worldDay, worldTime)\n", Map.of());
        float[] pool = u.evaluate(state(365L * 24000 + 12345, 0f, 0.05f, null, GameValues.NONE));
        assertEquals(365f, pool[0]);
        assertEquals(12345f, pool[1]);
    }

    @Test
    void theSameDayAndSeedGiveTheSameType() throws Exception {
        int[] first = types(plan(), 200);
        int[] again = types(plan(), 200);
        assertArrayEquals(first, again);
        for (int t : first) {
            assertTrue(t >= 1 && t <= 8, "type " + t);
        }
    }

    @Test
    void yesterdayIsWhatTodayWas() throws Exception {
        CustomUniforms u = plan();
        for (long d = 0; d < 2000; d++) {
            assertEquals(typeOf(u, d), Math.round(weather(u, (d + 1) * 24000 + 20000)[0]), "day " + d);
        }
    }

    @Test
    void clearAndFairAreTheMostCommon() throws Exception {
        int[] types = types(plan(), 20000);
        int[] count = new int[9];
        for (int t : types) {
            count[t]++;
        }
        for (int t = 3; t <= 8; t++) {
            assertTrue(count[t] < count[1] && count[t] < count[2], "type " + t + " " + java.util.Arrays.toString(count));
        }
        assertTrue(count[1] + count[2] >= 0.40 * types.length, java.util.Arrays.toString(count));
        assertTrue(count[6] + count[7] + count[8] <= 0.25 * types.length, java.util.Arrays.toString(count));
        for (int t = 1; t <= 8; t++) {
            assertTrue(count[t] >= 0.03 * types.length, "type " + t + " " + java.util.Arrays.toString(count));
        }
    }

    @Test
    void noTypeLastsMoreThanThreeDays() throws Exception {
        for (int seed = 0; seed < 16; seed++) {
            int[] types = types(plan("WEATHER_SEED", String.valueOf(seed)), 20000);
            int run = 1;
            for (int d = 1; d < types.length; d++) {
                run = types[d] == types[d - 1] ? run + 1 : 1;
                assertTrue(run <= 3, "seed " + seed + " day " + d);
            }
        }
    }

    @Test
    void stormsClearIntoFreshDays() throws Exception {
        int[] types = types(plan(), 20000);
        int storms = 0;
        int fresh = 0;
        for (int d = 0; d + 1 < types.length; d++) {
            if (types[d] >= 6) {
                storms++;
                fresh += types[d + 1] <= 3 ? 1 : 0;
            }
        }
        assertTrue(fresh >= 0.5 * storms, fresh + " of " + storms);
    }

    @Test
    void seedsGiveDifferentRuns() throws Exception {
        int[] a = types(plan("WEATHER_SEED", "0"), 1000);
        int[] b = types(plan("WEATHER_SEED", "1"), 1000);
        int same = 0;
        for (int d = 0; d < a.length; d++) {
            same += a[d] == b[d] ? 1 : 0;
        }
        assertTrue(same < 400, same + " of 1000 days alike");
    }

    @Test
    void noFixedHourShowsTheSwitch() throws Exception {
        CustomUniforms u = plan();
        int[] bins = new int[24];
        float lowest = Float.MAX_VALUE;
        float highest = -Float.MAX_VALUE;
        for (long d = 0; d < 2000; d++) {
            float arrive = UnderwaterStylesTest.read(u, at(u, d * 24000 + 12000, 0f), "wxProbe")[0];
            lowest = Math.min(lowest, arrive);
            highest = Math.max(highest, arrive);
            bins[(int) Math.floorMod((long) Math.floor(arrive / 1000.0), 24L)]++;
        }
        assertTrue(highest - lowest >= 8000, lowest + " to " + highest);
        for (int b : bins) {
            assertTrue(b <= 0.2 * 2000, java.util.Arrays.toString(bins));
        }
    }

    @Test
    void theBlendIsContinuous() throws Exception {
        CustomUniforms u = plan();
        float[] before = weather(u, 0);
        for (long t = 10; t <= 60L * 24000; t += 10) {
            float[] now = weather(u, t);
            // What the sky shows: the old type's values eased toward the new type's. With the type numbers as
            // stand-in values, it moves at most as fast as the quickest change allows (and the blend may start over
            // between two days of the same type, which shows nothing).
            float shownBefore = before[0] + (before[1] - before[0]) * before[2];
            float shownNow = now[0] + (now[1] - now[0]) * now[2];
            assertTrue(Math.abs(shownNow - shownBefore) <= 7f * 15f / 1000f, "the sky steps at " + t);
            assertTrue(Math.abs(now[2] - before[2]) <= 15f / 1000f || now[0] != before[0] || now[1] != before[1]
                || now[0] == now[1], "blend steps at " + t);
            if (now[0] != before[0] || now[1] != before[1]) {
                assertEquals(1f, before[2], "a new change starts only once the last is done, at " + t);
                assertTrue(now[2] <= 0.001f, "a new change starts from its beginning, at " + t);
                assertEquals(before[1], now[0], "the sky before is the old one now, at " + t);
            }
            before = now;
        }
    }

    @Test
    void slowSpeedNeverOverlapsTheNextArrival() throws Exception {
        CustomUniforms u = plan("WEATHER_SPEED", "0.5");
        for (long d = 0; d < 2000; d++) {
            float[] p = UnderwaterStylesTest.read(u, at(u, d * 24000 + 12000, 0f), "wxProbe");
            assertTrue(p[1] >= 2000 && p[1] <= 8000, "length " + p[1]);
            assertTrue(p[0] + p[1] < 23000, "day " + d + " ends at " + (p[0] + p[1]));
        }
    }

    @Test
    void lockPinsTheType() throws Exception {
        for (int k = 1; k <= 8; k++) {
            CustomUniforms u = plan("WEATHER_LOCK", String.valueOf(k));
            for (long t : new long[] {0, 5000, 23999, 24000 * 7 + 3000}) {
                float[] w = weather(u, t);
                assertEquals(k, w[0]);
                assertEquals(k, w[1]);
                assertEquals(1f, w[2]);
            }
        }
    }

    @Test
    void theDayPlanHoldsOnHugeDaysAndAfterJumps() throws Exception {
        CustomUniforms u = plan();
        for (long day : new long[] {2000000, 100000000}) {
            int type = typeOf(u, day);
            assertTrue(type >= 1 && type <= 8, "day " + day + " type " + type);
            assertEquals(type, typeOf(plan(), day));
            float[] jumped = weather(u, day * 24000 + 3000 + 1000000);
            for (float v : jumped) {
                assertTrue(Float.isFinite(v));
            }
            assertTrue(jumped[2] >= 0f && jumped[2] <= 1f);
        }
    }
}
