package dev.afterglow.mod.vulkan.passes;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

/** The rule CloudMarchDeviceTest compares the pass's images to the pack's GLSL by (DriverTolerance). */
class DriverToleranceTest {
    /** r32f texels. */
    static ByteBuffer red(float... values) {
        ByteBuffer b = ByteBuffer.allocate(values.length * 4).order(ByteOrder.nativeOrder());
        for (int i = 0; i < values.length; i++) {
            b.putFloat(i * 4, values[i]);
        }
        return b;
    }

    /** rgba16f texels, four values each. */
    static ByteBuffer rgba(float... values) {
        ByteBuffer b = ByteBuffer.allocate(values.length * 2).order(ByteOrder.nativeOrder());
        for (int i = 0; i < values.length; i++) {
            b.putShort(i * 2, Float.floatToFloat16(values[i]));
        }
        return b;
    }

    static float[] distances(int n, float value) {
        float[] d = new float[n];
        java.util.Arrays.fill(d, value);
        return d;
    }

    @Test
    void identicalImagesPass() {
        assertNull(DriverTolerance.problem(red(1f, 2f, 1e6f, -1f), red(1f, 2f, 1e6f, -1f), 4));
    }

    @Test
    void upToThreeTexelsMayDifferByHalfAPercent() {
        float[] glsl = distances(20, 214.71764f);
        float[] port = glsl.clone();
        port[3] = 214.72224f;  // the Mesa 26.0.8 texel: 0.0021 % off
        port[7] = 100.05f;
        glsl[7] = 100.0f;      // 0.05 %
        port[9] = 0.0982666f;
        glsl[9] = 0.09802246f; // the wisps' llvmpipe texel: 0.25 %
        assertNull(DriverTolerance.problem(red(glsl), red(port), 4));
        port[11] = 214.8f;     // a fourth texel
        assertTrue(DriverTolerance.problem(red(glsl), red(port), 4).startsWith("4 texels differ"),
            DriverTolerance.problem(red(glsl), red(port), 4));
    }

    @Test
    void aTexelOffByMoreThanHalfAPercentFails() {
        assertNull(DriverTolerance.problem(red(100f, 50f), red(100.4f, 50f), 4));
        String problem = DriverTolerance.problem(red(100f, 50f), red(100.6f, 50f), 4);
        assertNotNull(problem);
        assertTrue(problem.contains("more than 0.5 %"), problem);
    }

    @Test
    void noneCoveredAndACloudNeverPassForEachOther() {
        // 1e6 (no cloud) and -1 (covered) are markers, not distances: no tolerance between them and a distance.
        assertNotNull(DriverTolerance.problem(red(1e6f), red(999_500f), 4));
        assertNotNull(DriverTolerance.problem(red(-1f), red(-1.0005f), 4));
        assertNotNull(DriverTolerance.problem(red(Float.NaN), red(1f), 4));
    }

    @Test
    void colourChannelsAreComparedEachWithinHalfAPercent() {
        float[] glsl = {0.5f, 0.4f, 0.3f, 0.9f, 0f, 0f, 0f, 0f};
        float[] port = {0.5f, 0.4f, 0.3f, 0.9004f, 0f, 0f, 0f, 0f}; // the next half float up from 0.9
        assertNull(DriverTolerance.problem(rgba(glsl), rgba(port), 8));
        port[1] = 0.41f;       // 2.5 %
        assertNotNull(DriverTolerance.problem(rgba(glsl), rgba(port), 8));
    }
}
