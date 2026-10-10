package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class UniformLayoutTest {
    static FrameState sample() {
        Vector3f v = new Vector3f(1, 2, 3);
        Matrix4f m = new Matrix4f().translation(7, 8, 9);
        return new FrameState(1920f, 1080f, 1920f / 1080f, 0.05f, 256f, 42, 0.016f, 12.5f, 6000, 3, 0.25f, 0.5f, 1,
            64f, 0.25f, new Vector3f(10, 20, 30), v, v, v, v, v, v, v, m, m, m, m, m, m);
    }

    @Test
    void offsetsFollowStd140() {
        UniformLayout l = UniformLayout.STANDARD;
        assertEquals(0, l.offsetOf("viewWidth"));
        assertEquals(4, l.offsetOf("viewHeight"));
        assertEquals(56, l.offsetOf("sunAngle"));
        assertEquals(64, l.offsetOf("cameraPosition"));
        assertEquals(80, l.offsetOf("previousCameraPosition"));
        assertEquals(176, l.offsetOf("skyColor"));
        assertEquals(192, l.offsetOf("gbufferModelView"));
        assertEquals(512, l.offsetOf("gbufferPreviousProjection"));
        assertEquals(576, l.size());
    }

    @Test
    void knowsItsMembers() {
        assertTrue(UniformLayout.STANDARD.has("frameTimeCounter"));
        assertFalse(UniformLayout.STANDARD.has("shadowProjection"));
    }

    @Test
    void writesValuesAtTheirOffsets() {
        ByteBuffer buf = ByteBuffer.allocate(UniformLayout.STANDARD.size()).order(ByteOrder.LITTLE_ENDIAN);
        UniformLayout.STANDARD.write(sample(), buf);
        assertEquals(1920f, buf.getFloat(0));
        assertEquals(42, buf.getInt(UniformLayout.STANDARD.offsetOf("frameCounter")));
        assertEquals(6000, buf.getInt(UniformLayout.STANDARD.offsetOf("worldTime")));
        assertEquals(20f, buf.getFloat(64 + 4));
        assertEquals(30f, buf.getFloat(64 + 8));
        // column-major: translation lives in column 3, elements 12..14
        assertEquals(7f, buf.getFloat(192 + 12 * 4));
        assertEquals(9f, buf.getFloat(192 + 14 * 4));
        assertEquals(0, buf.position());
    }

    @Test
    void glslBlockDeclaresPrefixedMembersInOrder() {
        String block = UniformLayout.STANDARD.glslBlock();
        assertTrue(block.startsWith("layout(std140) uniform AfterglowUniforms {\n"));
        assertTrue(block.contains("    float afterglow_u_viewWidth;\n"));
        assertTrue(block.contains("    int afterglow_u_frameCounter;\n"));
        assertTrue(block.contains("    vec3 afterglow_u_cameraPosition;\n"));
        assertTrue(block.contains("    mat4 afterglow_u_gbufferProjectionInverse;\n"));
        assertTrue(block.indexOf("afterglow_u_sunAngle") < block.indexOf("afterglow_u_cameraPosition"));
        assertTrue(block.endsWith("};\n"));
    }

    @Test
    void writingTwiceGivesTheSameBytesAndReusesItsScratchArray() {
        ByteBuffer a = ByteBuffer.allocate(UniformLayout.STANDARD.size()).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer b = ByteBuffer.allocate(UniformLayout.STANDARD.size()).order(ByteOrder.LITTLE_ENDIAN);
        UniformLayout.STANDARD.write(sample(), a);
        float[] scratch = UniformLayout.STANDARD.scratch();
        UniformLayout.STANDARD.write(sample(), b);
        assertSame(scratch, UniformLayout.STANDARD.scratch());
        assertEquals(a, b);
    }
}
