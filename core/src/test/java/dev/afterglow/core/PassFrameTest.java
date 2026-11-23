package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class PassFrameTest {
    static PassManifest fixture(String name) throws Exception {
        try (var in = PassFrameTest.class.getResourceAsStream("/passfixtures/" + name)) {
            assertNotNull(in, name + " is not checked in: run ./gradlew syncPassFixtures");
            return PassManifest.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void offsetsMatchTheGeneratedBlock() throws Exception {
        for (String name : new String[] {"fixture.slang.json", "fixture.comp.json"}) {
            PassManifest manifest = fixture(name);
            assertEquals(PassFrame.OFFSETS.size(), manifest.frame().size(), name);
            int end = 0;
            for (PassManifest.Member member : manifest.frame()) {
                assertEquals(member.offset(), PassFrame.OFFSETS.get(member.name()), name + " " + member.name());
                end = Math.max(end, member.offset() + member.size());
            }
            assertEquals(PassFrame.SIZE, end, name);
        }
        assertEquals(48, PassFrame.SIZE);
    }

    private static ByteBuffer buffer() {
        return ByteBuffer.allocate(PassFrame.SIZE).order(ByteOrder.nativeOrder());
    }

    @Test
    void writesSunHeightAndCustomValues() {
        FrameState noon = CustomUniformsTest.frame(6000, 70f, 0.016f, GameValues.NONE);
        float expected = new Vector3f(noon.sunPosition()).normalize().dot(new Vector3f(noon.upPosition()).normalize());
        assertTrue(expected > 0.9f, "the test frame has the sun high: " + expected);
        float[] custom = new float[CustomUniforms.SLOTS * 4];
        System.arraycopy(new float[] {0.5f, 1f, 2f, 1f}, 0, custom, 3 * 4, 4);
        custom[5 * 4] = 0.25f;
        custom[7 * 4] = 1.5f;
        ByteBuffer out = buffer();
        PassFrame.write(out, noon, 960, 540, custom, Map.of("agExposureMix", 3, "agExposureDarken", 5, "agTwilight", 7));
        assertEquals(960f, out.getFloat(0));
        assertEquals(540f, out.getFloat(4));
        assertEquals(1f / 960f, out.getFloat(8));
        assertEquals(1f / 540f, out.getFloat(12));
        assertEquals(0.5f, out.getFloat(16));
        assertEquals(1f, out.getFloat(20));
        assertEquals(2f, out.getFloat(24));
        assertEquals(1f, out.getFloat(28));
        assertEquals(0.016f, out.getFloat(32));
        assertEquals(0.25f, out.getFloat(36));
        assertEquals(expected, out.getFloat(40), 1e-6f);
        assertEquals(1.5f, out.getFloat(44));
        assertEquals(0, out.position(), "write leaves the buffer's position alone");
    }

    @Test
    void aMissingCustomValueIsZero() {
        ByteBuffer out = buffer();
        for (int i = 0; i < PassFrame.SIZE; i++) {
            out.put(i, (byte) 0x7f);
        }
        PassFrame.write(out, CustomUniformsTest.frame(6000, 70f, 0.016f, GameValues.NONE), 4, 4, new float[0], Map.of());
        assertEquals(0f, out.getFloat(16));
        assertEquals(0f, out.getFloat(28));
        assertEquals(0f, out.getFloat(36));
        assertEquals(0f, out.getFloat(44));
    }

    @Test
    void aSunWithNoDirectionIsOnTheHorizon() {
        assertEquals(0f, PassFrame.sunHeight(new Vector3f(), new Vector3f(0, 1, 0)));
        assertEquals(1f, PassFrame.sunHeight(new Vector3f(0, 5, 0), new Vector3f(0, 2, 0)), 1e-6f);
    }
}
