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

    /**
     * F(day) as the pool reports it: agWeather.y at day * 24000 + 18000 (every change is done by then, and the next
     * day's front has not set out).
     */
    static int typeOf(CustomUniforms u, long day) {
        return Math.round(weather(u, day * 24000 + 18000)[1]);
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
            assertEquals(typeOf(u, d), Math.round(weather(u, (d + 1) * 24000 + 18000)[0]), "day " + d);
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

    // The spec's table as tuned against the Cumulus views (2026-12-01: building, overcast, unsettled), by type 1..8: coverage, towers (Building's at full afternoon), near, far, wisps, haze, dawn mist.
    static final float[][] TABLE = {
        {0.2f, 0f, 0.1f, 0.4f, 0.6f, 0.6f, 1.0f},
        {1.0f, 0.5f, 0.7f, 1.0f, 1.0f, 0.9f, 1.0f},
        {0.3f, 0f, 0.2f, 0.5f, 1.2f, 1.0f, 0.8f},
        {0.6f, 0.3f, 0.3f, 0.8f, 0.8f, 1.8f, 0.5f},
        {1.05f, 2.0f, 0.45f, 1.6f, 1.2f, 1.3f, 0.6f},
        {0.4f, 0f, 0.3f, 0.4f, 1.0f, 1.2f, 0.6f},
        {1.25f, 0f, 1.3f, 1.2f, 0.6f, 1.3f, 1.2f},
        {1.3f, 0.7f, 1.2f, 1.0f, 1.8f, 0.8f, 0.7f},
    };

    /** The type table's own values (before the air's memory adds to them), read through probes of its variables. */
    static final String TABLE_PROBE = "uniform.vec4.wxTableA=vec4(wxCover, wxTowers, wxNear, wxFar)\n"
        + "uniform.vec4.wxTableB=vec4(wxWisps, wxHaze, wxMist, wxClearing)";

    /** The table's scales: coverage, towers, near, far, wisps, haze, dawn mist, haze clearing. */
    static float[] scales(CustomUniforms u, float[] pool) {
        float[] a = UnderwaterStylesTest.read(u, pool, "wxTableA");
        float[] b = UnderwaterStylesTest.read(u, pool, "wxTableB");
        return new float[] {a[0], a[1], a[2], a[3], b[0], b[1], b[2], b[3]};
    }

    @Test
    void varietyOffIsTodayBitForBit() throws Exception {
        Map<String, int[]> today = today();
        for (int i = 0; i < FRAMES.size(); i++) {
            CustomUniforms u = UnderwaterStylesTest.uniforms(Map.of("WEATHER_VARIETY", "0"), List.of());
            float[] pool = settled(u, FRAMES.get(i));
            int checked = 0;
            for (Map.Entry<String, Integer> slot : u.slots().entrySet()) {
                int[] bits = today.get(key(i, slot.getKey()));
                if (bits == null) {
                    continue;
                }
                checked++;
                for (int c = 0; c < 4; c++) {
                    assertEquals(bits[c], Float.floatToRawIntBits(pool[slot.getValue() * 4 + c]),
                        "frame " + i + " " + slot.getKey() + "." + "xyzw".charAt(c));
                }
            }
            assertEquals(50, checked, "every uniform of today is still there");
        }
    }

    @Test
    void lockedTypesAreTheTable() throws Exception {
        for (int k = 1; k <= 8; k++) {
            CustomUniforms u = probe(Map.of("WEATHER_LOCK", String.valueOf(k), "WEATHER_VARIETY", "2"), TABLE_PROBE);
            float[] s = scales(u, at(u, 7000, 0f));
            for (int c = 0; c < 7; c++) {
                assertEquals(TABLE[k - 1][c], s[c], 1e-6f, "type " + k + " column " + c);
            }
            assertEquals(Math.max(0.5f, Math.min(1.4f, 2f - TABLE[k - 1][5])), s[7], 1e-6f, "type " + k + " clearing");
        }
    }

    @Test
    void buildingTowersFollowTheHour() throws Exception {
        CustomUniforms u = probe(Map.of("WEATHER_LOCK", "5", "WEATHER_VARIETY", "2"), TABLE_PROBE);
        assertEquals(1f, scales(u, at(u, 1000, 0f))[1], 1e-6f, "morning");
        assertEquals(2.0f, scales(u, at(u, 9000, 0f))[1], 1e-6f, "afternoon");
        assertEquals(1f, scales(u, at(u, 16000, 0f))[1], 1e-6f, "night");
    }

    @Test
    void mildIsEightTenthsOfFull() throws Exception {
        CustomUniforms full = probe(Map.of("WEATHER_LOCK", "5", "WEATHER_VARIETY", "2"), TABLE_PROBE);
        CustomUniforms mild = probe(Map.of("WEATHER_LOCK", "5", "WEATHER_VARIETY", "1"), TABLE_PROBE);
        float[] f = scales(full, at(full, 7000, 0f));
        float[] m = scales(mild, at(mild, 7000, 0f));
        for (int c = 0; c < 7; c++) {
            assertEquals(0.8f * (f[c] - 1f), m[c] - 1f, 1e-6f, "column " + c);
        }
    }

    /** agSkyWeather (grey, deep, milk), the sun's and the clouds' scales against Weather Variety off, of a locked type at noon. */
    static float[] skyOf(int type, String variety) throws Exception {
        CustomUniforms u = probe(Map.of("WEATHER_LOCK", String.valueOf(type), "WEATHER_VARIETY", variety), "");
        float[] pool = at(u, 6000, 0f);
        float[] sky = UnderwaterStylesTest.read(u, pool, "agSkyWeather");
        CustomUniforms off = probe(Map.of("WEATHER_LOCK", String.valueOf(type), "WEATHER_VARIETY", "0"), "");
        float[] offPool = at(off, 6000, 0f);
        float sun = UnderwaterStylesTest.read(u, pool, "agSunStrength")[0]
            / UnderwaterStylesTest.read(off, offPool, "agSunStrength")[0];
        float cloud = UnderwaterStylesTest.read(u, pool, "agCloudTint")[0]
            / UnderwaterStylesTest.read(off, offPool, "agCloudTint")[0];
        return new float[] {sky[0], sky[1], sky[2], sun, cloud};
    }

    @Test
    void eachTypeHasASkyOfItsOwn() throws Exception {
        float[] clear = skyOf(1, "2"), fair = skyOf(2, "2"), hazy = skyOf(4, "2"), sheet = skyOf(6, "2"),
            overcast = skyOf(7, "2");
        // Clear and fair days keep today's sky; overcast is the greyest, under the dimmest sun and greyest clouds;
        // a grey sheet greys it less; a hazy day turns it milky.
        assertArrayEquals(new float[] {0f, 0f, 0f}, java.util.Arrays.copyOf(fair, 3));
        assertEquals(0f, clear[0]);
        // (a grey sheet's own veil is drawn since stage C, so its sky greys less than overcast's still does)
        assertTrue(overcast[0] > 2f * sheet[0] && sheet[0] > 0.1f, overcast[0] + " " + sheet[0]);
        assertTrue(overcast[3] < sheet[3] && sheet[3] < 1f && clear[3] > 1f, overcast[3] + " " + sheet[3] + " " + clear[3]);
        assertTrue(overcast[4] < sheet[4] && sheet[4] < 1f && fair[4] == 1f, overcast[4] + " " + sheet[4]);
        assertTrue(hazy[2] > 0.4f && hazy[2] > 2f * overcast[2], hazy[2] + " " + overcast[2]);
        // Mild goes most of the way.
        assertTrue(skyOf(7, "1")[0] > 0.5f, String.valueOf(skyOf(7, "1")[0]));
    }

    /** agHighCloud and agTwilight of a locked type at noon, with these options too. */
    static float[][] highOf(int type, String... options) throws Exception {
        Map<String, String> o = new LinkedHashMap<>(Map.of("WEATHER_LOCK", String.valueOf(type), "WEATHER_VARIETY", "2",
            "CLOUDS", "4"));
        for (int i = 0; i < options.length; i += 2) {
            o.put(options[i], options[i + 1]);
        }
        CustomUniforms u = probe(o, "");
        float[] pool = at(u, 6000, 0f);
        return new float[][] {UnderwaterStylesTest.read(u, pool, "agHighCloud"),
            UnderwaterStylesTest.read(u, pool, "agTwilight")};
    }

    @Test
    void highCloudFollowsTheType() throws Exception {
        float[][] high = new float[9][];
        for (int k = 1; k <= 8; k++) {
            high[k] = highOf(k)[0];
        }
        for (int k = 1; k <= 8; k++) {
            if (k != 3) {
                assertTrue(high[3][0] > high[k][0], "high fluff has the most streaks, not " + k);
            }
            if (k != 6) {
                assertTrue(high[6][1] > high[k][1], "grey sheet has the most veil, not " + k);
            }
        }
        assertTrue(high[1][0] < 0.125f && high[1][1] == 0f, "clear: a few streaks, no veil");
        assertEquals(0.5f, high[3][0], 1e-6f, "high fluff: half the table's streaks");
        assertEquals(0.5f, high[6][1], 1e-6f, "grey sheet: half the table's veil");
        assertEquals(0f, high[2][1], "fair: no veil");
        assertTrue(high[7][1] > 0.2f && high[7][0] == 0f, "overcast: a veil, no streaks");
        assertTrue(high[3][2] > 1000f, "the layer is far above the Cumulus: " + high[3][2]);
    }

    @Test
    void blockyCloudsHaveNoHighCloud() throws Exception {
        for (int k = 1; k <= 8; k++) {
            float[] high = highOf(k, "CLOUDS", "3")[0];
            assertEquals(0f, high[0]);
            assertEquals(0f, high[1]);
        }
        assertTrue(highOf(3, "CLOUDS", "2")[0][0] > 0f, "Soft keeps it");
    }

    @Test
    void weatherLayersOffClearsTheHighCloud() throws Exception {
        for (int k = 1; k <= 8; k++) {
            float[] high = highOf(k, "WEATHER_LAYERS", "0")[0];
            assertEquals(0f, high[0]);
            assertEquals(0f, high[1]);
        }
    }

    @Test
    void sunsetsGlowWithStreaksAndDimUnderTheDeck() throws Exception {
        float plain = highOf(2, "WEATHER_VARIETY", "0")[1][2];
        assertTrue(highOf(3)[1][2] > plain * 1.3f, "high fluff: " + highOf(3)[1][2] + " against " + plain);
        assertTrue(highOf(7)[1][2] < plain, "overcast: " + highOf(7)[1][2] + " against " + plain);
        assertTrue(highOf(3)[1][3] > highOf(2, "WEATHER_VARIETY", "0")[1][3], "alpenglow too");
    }

    static float baseAt(CustomUniforms u, long worldTime, float rain) {
        float[] pool = settled(u, new Frame(worldTime, rain));
        assertEquals(0f, UnderwaterStylesTest.read(u, pool, "agHot")[0], "no hot biome here");
        assertEquals(0f, UnderwaterStylesTest.read(u, pool, "agHumid")[0], "no humid biome here");
        return UnderwaterStylesTest.read(u, pool, "agCloudBase")[0];
    }

    @Test
    void theCloudBaseRisesThroughTheDayAndSinksInRain() throws Exception {
        // A new pack each time: the hour's part is eased in real time (a jump of the clock moves it over a minute).
        java.util.function.Supplier<CustomUniforms> u = () -> {
            try {
                return UnderwaterStylesTest.uniforms(Map.of("CLOUD_BASE_RISE", "1.0"), List.of());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
        assertEquals(-16f, baseAt(u.get(), 0, 0f), 0.01f, "night");
        assertEquals(16f, baseAt(u.get(), 4500, 0f), 0.01f, "mid-morning");
        assertEquals(48f, baseAt(u.get(), 8000, 0f), 0.01f, "early afternoon");
        assertEquals(48f, baseAt(u.get(), 11000, 0f), 0.01f, "late afternoon");
        assertEquals(16f, baseAt(u.get(), 15000, 0f), 0.01f, "evening");
        assertEquals(-16f, baseAt(u.get(), 20000, 0f), 0.01f, "night again");
        assertEquals(16f, baseAt(u.get(), 8000, 1f), 0.01f, "rain lowers it");
        // And a jump of the clock from night to noon moves it smoothly, not in one frame.
        CustomUniforms jump = u.get();
        settled(jump, new Frame(0, 0f));
        float first = UnderwaterStylesTest.read(jump, at(jump, 8000, 0f), "agCloudBase")[0];
        assertTrue(first < -14f, "a frame after the jump: " + first);
    }

    @Test
    void cloudBaseRiseOffKeepsOneHeight() throws Exception {
        CustomUniforms u = UnderwaterStylesTest.uniforms(Map.of("CLOUD_BASE_RISE", "0.0"), List.of());
        for (Frame frame : FRAMES) {
            float[] pool = settled(u, frame);
            assertEquals(0, Float.floatToRawIntBits(UnderwaterStylesTest.read(u, pool, "agCloudBase")[0]),
                "at " + frame);
        }
    }

    @Test
    void varietyOffLeavesTheSkyAlone() throws Exception {
        for (int k = 0; k <= 8; k++) {
            for (Frame frame : FRAMES) {
                CustomUniforms u = UnderwaterStylesTest.uniforms(Map.of("WEATHER_VARIETY", "0", "WEATHER_LOCK",
                    String.valueOf(k)), List.of());
                float[] pool = settled(u, frame);
                float[] sky = UnderwaterStylesTest.read(u, pool, "agSkyWeather");
                for (int c = 0; c < 3; c++) {
                    assertEquals(0, Float.floatToRawIntBits(sky[c]), "type " + k + " " + "xyz".charAt(c));
                }
                float[] high = UnderwaterStylesTest.read(u, pool, "agHighCloud");
                assertEquals(0, Float.floatToRawIntBits(high[0]), "type " + k + " streaks");
                assertEquals(0, Float.floatToRawIntBits(high[1]), "type " + k + " veil");
            }
        }
    }

    @Test
    void domainVarietyIsSeparate() throws Exception {
        CustomUniforms noClouds = probe(Map.of("WEATHER_LOCK", "4", "WEATHER_VARIETY", "2", "CLOUD_VARIETY", "0"), TABLE_PROBE);
        float[] a = scales(noClouds, at(noClouds, 7000, 0f));
        assertArrayEquals(new float[] {1, 1, 1, 1, 1}, java.util.Arrays.copyOf(a, 5));
        assertEquals(1.8f, a[5], 1e-6f);
        CustomUniforms noFog = probe(Map.of("WEATHER_LOCK", "4", "WEATHER_VARIETY", "2", "FOG_VARIETY", "0"), TABLE_PROBE);
        float[] b = scales(noFog, at(noFog, 7000, 0f));
        assertEquals(0.6f, b[0], 1e-6f);
        assertArrayEquals(new float[] {1, 1, 1}, java.util.Arrays.copyOfRange(b, 5, 8));
        CustomUniforms strong = probe(Map.of("WEATHER_LOCK", "4", "WEATHER_VARIETY", "2", "CLOUD_VARIETY", "2"), TABLE_PROBE);
        assertEquals(1f + 1.4f * (0.6f - 1f), scales(strong, at(strong, 7000, 0f))[0], 1e-6f);
    }

    @Test
    void everyOptionValueGivesFiniteScales() throws Exception {
        for (String variety : List.of("0", "1", "2")) {
            for (String speed : List.of("0.5", "1.0", "2.0")) {
                for (int lock = 0; lock <= 8; lock++) {
                    CustomUniforms u = probe(Map.of("WEATHER_VARIETY", variety, "WEATHER_SPEED", speed,
                        "WEATHER_LOCK", String.valueOf(lock), "FOG_VARIETY", "2", "CLOUD_VARIETY", "2", "WEATHER_SEED", "15"), "");
                    for (long t : new long[] {0, 4000, 9000, 23999, 3L * 24000 + 500}) {
                        for (float v : at(u, t, 0.5f)) {
                            assertTrue(Float.isFinite(v), variety + " " + speed + " " + lock + " at " + t);
                        }
                    }
                }
            }
        }
    }

    @Test
    void weatherOptionsAreMood() throws Exception {
        OptionKinds kinds = OptionKinds.parse(BuiltinPackTest.properties(), BuiltinPackTest.options().options());
        for (String name : List.of("WEATHER_VARIETY", "WEATHER_LOCK", "WEATHER_SPEED", "WEATHER_SEED", "FOG_VARIETY",
                "CLOUD_VARIETY")) {
            assertTrue(kinds.mood().contains(name), name + " is mood");
        }
        assertEquals(List.of(), kinds.warnings());
    }

    @Test
    void everyTypeCompilesEverywhere() throws Exception {
        for (int k = 1; k <= 8; k++) {
            for (String dimension : List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")) {
                BuiltinPackTest.compile(dimension, Map.of("WEATHER_LOCK", String.valueOf(k)));
            }
        }
        BuiltinPackTest.compile(Map.of("SHADOWS", "false", "WEATHER_LOCK", "7"));
        for (String clouds : List.of("0", "1", "2", "3", "4")) {
            BuiltinPackTest.compile(Map.of("CLOUDS", clouds, "WEATHER_LOCK", "8"));
        }
    }

    @Test
    void staysWithinTheUniformBudget() throws Exception {
        CustomUniforms u = UnderwaterStylesTest.uniforms(Map.of(), List.of());
        assertEquals(58, u.slots().size());
        assertEquals(List.of(), u.warnings());
    }

    static final String FRONT_PROBE = PLAN_PROBE;

    @Test
    void theFrontIsInertWithoutAChange() throws Exception {
        CustomUniforms off = probe(Map.of("WEATHER_VARIETY", "0"), FRONT_PROBE);
        for (long t = 0; t < 30L * 24000; t += 700) {
            float[] f = UnderwaterStylesTest.read(off, at(off, t, 0f), "agWeatherFront");
            assertEquals(1f, f[0]);
            assertEquals(1f, f[1]);
        }
        for (int k = 1; k <= 8; k++) {
            CustomUniforms locked = probe(Map.of("WEATHER_LOCK", String.valueOf(k), "WEATHER_VARIETY", "2"), "");
            float[] f = UnderwaterStylesTest.read(locked, at(locked, 9000, 0f), "agWeatherFront");
            assertEquals(f[0], f[1], "type " + k);
        }
    }

    @Test
    void theFrontCrossesTheCamera() throws Exception {
        CustomUniforms u = probe(Map.of("WEATHER_VARIETY", "2"), FRONT_PROBE);
        int crossings = 0;
        for (long d = 0; d < 40; d++) {
            float[] start = UnderwaterStylesTest.read(u, at(u, d * 24000 + 12000, 0f), "wxProbe");
            long arrive = d * 24000 + (long) Math.ceil(start[0]);
            float length = start[1];
            float[] first = UnderwaterStylesTest.read(u, at(u, arrive, 0f), "agWeatherFront");
            float[] middle = UnderwaterStylesTest.read(u, at(u, arrive + (long) (length / 2), 0f), "agWeatherFront");
            float[] last = UnderwaterStylesTest.read(u, at(u, arrive + (long) length + 1, 0f), "agWeatherFront");
            assertEquals(6000f, first[3]);
            assertEquals(6000f, first[2], 15f, "day " + d + " starts upwind");
            assertEquals(0f, middle[2], 15f, "day " + d + " over the camera halfway");
            assertEquals(-6000f, last[2], 100f, "day " + d + " ends downwind");
            float[] w = weather(u, arrive + (long) (length / 2));
            assertEquals(0.5f, w[2], 0.01f, "the camera's blend is halfway when the front is over it");
            crossings += first[0] != first[1] ? 1 : 0;
        }
        assertTrue(crossings > 10, crossings + " days change the clouds");
    }

    @Test
    void theKeeperAndBlockyReadTheFront() throws Exception {
        String keeper = BuiltinPackTest.clusterPassSource(Map.of("CLOUDS", "4"));
        assertNotNull(keeper);
        assertTrue(UnderwaterStylesTest.function(keeper, "void clusterBirth(").contains("weatherFrontCover("),
            "the keeper's births follow the front");
        String blocky = BuiltinPackTest.deferred2Source(Map.of("CLOUDS", "3"));
        assertTrue(UnderwaterStylesTest.function(blocky, "float blockyCover(").contains("weatherFrontCover("), "Blocky");
        String soft = BuiltinPackTest.deferred2Source(Map.of("CLOUDS", "2"));
        assertTrue(UnderwaterStylesTest.function(soft, "float softCover(").contains("weatherFrontCover("), "Soft");
    }

    @Test
    void netherAndEndFogIgnoreTheWeather() throws Exception {
        for (String dimension : List.of("minecraft:the_nether", "minecraft:the_end")) {
            int found = 0;
            for (var program : BuiltinPackTest.compile(dimension, Map.of()).programs()) {
                String source = program.fragmentSource();
                if (source != null && source.contains("float hazeAmountWorld(")) {
                    found++;
                    assertTrue(UnderwaterStylesTest.function(source, "float hazeAmountWorld(")
                        .contains("agFogDensity / agWeather.w"), dimension + " " + program.name());
                }
            }
            assertTrue(found > 0, dimension + " has haze");
        }
        try (var files = java.nio.file.Files.list(Path.of("../src/main/passes/cloudmarch"))) {
            for (Path file : files.toList()) {
                assertFalse(java.nio.file.Files.readString(file).contains("weatherFrontCover"), file + " stays as it was");
            }
        }
    }

    /** lib/weather.glsl's weatherFrontCover, for a place u blocks upwind of the camera (the wind does not matter here). */
    static double frontCover(float[] front, double u) {
        if (front[0] == front[1]) {
            return 1.0;
        }
        double w = front[3];
        double local = smooth(-w, w, u - front[2]);
        double here = front[0] + (front[1] - front[0]) * smooth(-w, w, -front[2]);
        if (here <= 1e-3) {
            return 1.0;
        }
        return (front[0] + (front[1] - front[0]) * local) / here;
    }

    static double smooth(double e0, double e1, double x) {
        double t = Math.max(0, Math.min(1, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    /** The coverage the shaders read at a place u blocks upwind: agAirMix.y times the front. */
    static double coverAt(CustomUniforms u, float[] pool, double upwind) {
        return UnderwaterStylesTest.read(u, pool, "agAirMix")[1]
            * frontCover(UnderwaterStylesTest.read(u, pool, "agWeatherFront"), upwind);
    }

    static final double[] PLACES = {-12000, -4000, -2000, 0, 2000, 4000, 12000};

    @Test
    void coverageNeverGoesNegative() throws Exception {
        CustomUniforms u = probe(Map.of("WEATHER_VARIETY", "2", "CLOUD_VARIETY", "2"), "");
        for (long t = 0; t < 40L * 24000; t += 250) {
            float[] pool = at(u, t, 0f);
            float[] front = UnderwaterStylesTest.read(u, pool, "agWeatherFront");
            assertTrue(front[0] >= 0 && front[1] >= 0, "front at " + t);
            assertTrue(UnderwaterStylesTest.read(u, pool, "agCloudMix")[0] >= 0, "near at " + t);
            assertTrue(UnderwaterStylesTest.read(u, pool, "agCloudMix")[1] >= 0, "far at " + t);
            assertTrue(UnderwaterStylesTest.read(u, pool, "agCumulus")[1] >= 0, "towers at " + t);
            for (double place : PLACES) {
                double cover = coverAt(u, pool, place);
                assertTrue(cover >= 0 && cover <= 2.0, "coverage " + cover + " at " + place + ", tick " + t);
            }
            assertEquals(1.0, frontCover(front, 0), 1e-6, "the camera's own coverage at " + t);
        }
    }

    @Test
    void theFrontIsInertBetweenChanges() throws Exception {
        CustomUniforms u = probe(Map.of("WEATHER_VARIETY", "2"), "");
        for (long d = 0; d < 60; d++) {
            float[] front = UnderwaterStylesTest.read(u, at(u, d * 24000 + 18000, 0f), "agWeatherFront");
            assertEquals(front[0], front[1], "day " + d + " evening");
        }
    }

    @Test
    void theFarSkyNeverPops() throws Exception {
        for (String speed : List.of("0.5", "1.0", "2.0")) {
            CustomUniforms u = probe(Map.of("WEATHER_VARIETY", "2", "WEATHER_SPEED", speed), "");
            double[] before = null;
            for (long t = 0; t < 40L * 24000; t += 10) {
                float[] pool = at(u, t, 0f);
                double[] now = new double[PLACES.length];
                for (int i = 0; i < PLACES.length; i++) {
                    now[i] = coverAt(u, pool, PLACES[i]);
                    if (before != null) {
                        // Per half second of play; a faster Weather Speed changes faster, as asked.
                        double limit = (Math.abs(PLACES[i]) > 5000 ? 0.1 : 0.03) * Math.max(1.0, Double.parseDouble(speed));
                        assertTrue(Math.abs(now[i] - before[i]) <= limit,
                            "speed " + speed + ": " + before[i] + " to " + now[i] + " at " + PLACES[i] + ", tick " + t);
                    }
                }
                before = now;
            }
        }
    }
}
