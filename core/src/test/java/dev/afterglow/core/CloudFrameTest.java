package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The cloud march's frame block (src/main/passes/cloudmarch/frame.slang) against the SPIR-V and the uniform block. */
class CloudFrameTest {
    static PassManifest fixture(String name) throws Exception {
        try (var in = CloudFrameTest.class.getResourceAsStream("/passfixtures/" + name)) {
            assertNotNull(in, name + " is not checked in: run ./gradlew syncPassFixtures");
            return PassManifest.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void offsetsMatchTheGeneratedBlock() throws Exception {
        for (String name : new String[] {"passes/cloudmarch/march.json", "passes/cloudmarch/history.json"}) {
            PassManifest manifest = fixture(name);
            assertTrue(CloudFrame.OFFSETS.containsKey("agWisps"));
            assertTrue(CloudFrame.OFFSETS.containsKey("agCloudBase"), "the day's cloud base reaches the march");
            assertTrue(CloudFrame.OFFSETS.containsKey("agGiantForm"), "Giant Form reaches the march");
            assertEquals(CloudFrame.OFFSETS.size(), manifest.frame().size(), name);
            int end = 0;
            for (PassManifest.Member member : manifest.frame()) {
                assertEquals(member.offset(), CloudFrame.OFFSETS.get(member.name()), name + " " + member.name());
                end = Math.max(end, member.offset() + member.size());
            }
            assertEquals(CloudFrame.SIZE, (end + 15) / 16 * 16, name);
        }
    }

    private static ByteBuffer buffer(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.nativeOrder());
    }

    @Test
    void writesEveryStandardMemberAsTheUniformBlockDoes() {
        FrameState state = UniformLayoutTest.sample();
        ByteBuffer block = buffer(UniformLayout.STANDARD.size());
        UniformLayout.STANDARD.write(state, block);
        UniformLayout.STANDARD.writeViewSize(block, 640, 360);
        ByteBuffer out = buffer(CloudFrame.SIZE);
        CloudFrame.write(out, state, 640, 360, new float[CustomUniforms.SLOTS * 4], Map.of());
        int standard = 0;
        for (Map.Entry<String, Integer> member : CloudFrame.OFFSETS.entrySet()) {
            if (!UniformLayout.STANDARD.has(member.getKey())) {
                continue;
            }
            standard++;
            int from = UniformLayout.STANDARD.offsetOf(member.getKey());
            for (int i = 0; i < CloudFrame.sizeOf(member.getKey()); i++) {
                assertEquals(block.get(from + i), out.get(member.getValue() + i), member.getKey() + " byte " + i);
            }
        }
        assertEquals(26, standard, "every standard member the clouds read");
        assertEquals(640f, out.getFloat(CloudFrame.OFFSETS.get("viewWidth")));
        assertEquals(0, out.position(), "write leaves the buffer's position alone");
    }

    @Test
    void customUniformsCarryAllFourComponents() {
        float[] custom = new float[CustomUniforms.SLOTS * 4];
        System.arraycopy(new float[] {0.5f, 1f, 2f, 3f}, 0, custom, 9 * 4, 4);
        ByteBuffer out = buffer(CloudFrame.SIZE);
        CloudFrame.write(out, UniformLayoutTest.sample(), 640, 360, custom, Map.of("agClouds", 9));
        int at = CloudFrame.OFFSETS.get("agClouds");
        assertEquals(0.5f, out.getFloat(at));
        assertEquals(1f, out.getFloat(at + 4));
        assertEquals(2f, out.getFloat(at + 8));
        assertEquals(3f, out.getFloat(at + 12));
    }

    @Test
    void theClusterOptionsReachTheBlock() {
        // Near/Far Clouds, Cloud Day Cycle, Clear Sun; Near Distance and Giant Size; the camera biome's dampness.
        String[] names = {"agCloudMix", "agCloudMix2", "agHumid"};
        float[] custom = new float[CustomUniforms.SLOTS * 4];
        Map<String, Integer> slots = new java.util.HashMap<>();
        for (int n = 0; n < names.length; n++) {
            for (int c = 0; c < 4; c++) {
                custom[(20 + n) * 4 + c] = 1f + n * 4 + c;
            }
            slots.put(names[n], 20 + n);
        }
        ByteBuffer out = buffer(CloudFrame.SIZE);
        CloudFrame.write(out, UniformLayoutTest.sample(), 640, 360, custom, slots);
        for (int n = 0; n < names.length; n++) {
            Integer at = CloudFrame.OFFSETS.get(names[n]);
            assertNotNull(at, names[n]);
            for (int c = 0; c < 4; c++) {
                assertEquals(1f + n * 4 + c, out.getFloat(at + c * 4), names[n] + " component " + c);
            }
        }
    }

    @Test
    void aMissingCustomUniformIsZero() {
        ByteBuffer out = buffer(CloudFrame.SIZE);
        for (int i = 0; i < CloudFrame.SIZE; i++) {
            out.put(i, (byte) 7);
        }
        CloudFrame.write(out, UniformLayoutTest.sample(), 640, 360, new float[CustomUniforms.SLOTS * 4], Map.of());
        int at = CloudFrame.OFFSETS.get("agCumulus");
        for (int i = 0; i < 16; i++) {
            assertEquals(0, out.get(at + i), "agCumulus byte " + i);
        }
    }
}
