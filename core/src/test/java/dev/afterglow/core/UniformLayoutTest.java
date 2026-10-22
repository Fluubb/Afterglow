package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector2i;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class UniformLayoutTest {
    static FrameState sample() {
        Vector3f v = new Vector3f(1, 2, 3);
        Matrix4f m = new Matrix4f().translation(7, 8, 9);
        return new FrameState(1920f, 1080f, 1920f / 1080f, 0.05f, 256f, 42, 0.016f, 12.5f, 6000, 3, 0.25f, 0.5f, 1,
            64f, 0.25f, new Vector3f(10, 20, 30), v, v, v, v, v, v, v, m, m, m, m, m, m,
            8f, 136f, 0.75f, 192f, new Vector2i(32, 240), new Vector2f(31.6f, 200.4f), 0.4f, 0.9f, 1f, 0.25f, 0.02f, m, m, m, m, 1f, 0f, 1f, 0f, m, m, new Vector2f(0.25f, -0.5f), m, 1234.5f,
            new GameValues(0.5f, 0.25f, 0f, 3, 7, 0.7f, 1, 1024, 512));
    }

    @Test
    void smoothWorldSecondsForTheClouds() {
        UniformLayout l = UniformLayout.STANDARD;
        ByteBuffer buf = ByteBuffer.allocate(l.size()).order(ByteOrder.LITTLE_ENDIAN);
        l.write(sample(), buf);
        assertEquals(1234.5f, buf.getFloat(l.offsetOf("afterglowWorldSeconds")));
        assertTrue(l.offsetOf("afterglowWorldSeconds") > l.offsetOf("cameraPositionInt"), "appended: no earlier member moves");
    }

    @Test
    void theCameraAsAWholeBlockAndAFraction() {
        Vector3f v = new Vector3f(1, 2, 3);
        Matrix4f m = new Matrix4f();
        FrameState s = new FrameState(1920f, 1080f, 1920f / 1080f, 0.05f, 256f, 42, 0.016f, 12.5f, 6000, 3, 0.25f, 0.5f, 1,
            64f, 0.25f, new Vector3f(-54.25f, 65.5f, -88.75f), new Vector3f(-54.5f, 65.5f, -88f), v, v, v, v, v, v, m, m, m, m, m, m,
            8f, 136f, 0.75f, 192f, new Vector2i(32, 240), new Vector2f(31.6f, 200.4f), 0.4f, 0.9f, 1f, 0.25f, 0.02f, m, m, m, m, 1f, 0f, 1f, 0f, m, m, new Vector2f(0.25f, -0.5f), m, 1234.5f,
            new GameValues(0.5f, 0.25f, 0f, 3, 7, 0.7f, 1, 1024, 512));
        UniformLayout l = UniformLayout.STANDARD;
        ByteBuffer buf = ByteBuffer.allocate(l.size()).order(ByteOrder.LITTLE_ENDIAN);
        l.write(s, buf);
        int i = l.offsetOf("cameraPositionInt");
        assertArrayEquals(new int[] {-55, 65, -89}, new int[] {buf.getInt(i), buf.getInt(i + 4), buf.getInt(i + 8)});
        int f = l.offsetOf("cameraPositionFract");
        assertArrayEquals(new float[] {0.75f, 0.5f, 0.25f}, new float[] {buf.getFloat(f), buf.getFloat(f + 4), buf.getFloat(f + 8)});
        int pi = l.offsetOf("previousCameraPositionInt");
        assertArrayEquals(new int[] {-55, 65, -88}, new int[] {buf.getInt(pi), buf.getInt(pi + 4), buf.getInt(pi + 8)});
        int pf = l.offsetOf("previousCameraPositionFract");
        assertArrayEquals(new float[] {0.5f, 0.5f, 0f}, new float[] {buf.getFloat(pf), buf.getFloat(pf + 4), buf.getFloat(pf + 8)});
        assertTrue(l.glslBlock().contains("    ivec3 afterglow_u_cameraPositionInt;\n"));
        int atlas = l.offsetOf("atlasSize");
        assertArrayEquals(new int[] {1024, 512}, new int[] {buf.getInt(atlas), buf.getInt(atlas + 4)});
        assertTrue(l.offsetOf("cameraPositionInt") > l.offsetOf("biome_precipitation"), "appended: no earlier member moves");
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
        assertEquals(576, l.offsetOf("fogStart"), "new members follow the old ones: no existing offset moves");
        assertEquals(588, l.offsetOf("fogScale"));
        assertEquals(632, l.offsetOf("framemod600"));
        assertEquals(640, l.offsetOf("eyeBrightness"), "ivec2 aligns to 8");
        assertEquals(648, l.offsetOf("eyeBrightnessSmooth"));
        assertEquals(656, l.offsetOf("shadowModelView"));
        assertEquals(912, l.offsetOf("afterglowDepthScale"));
        assertEquals(928, l.offsetOf("afterglowViewBob"));
        assertEquals(1056, l.offsetOf("blindness"));
        assertEquals(1068, l.offsetOf("moonPhase"));
        assertEquals(1088, l.offsetOf("cameraPositionInt"), "ivec3 aligns to 16");
        assertEquals(1152, l.offsetOf("atlasSize"), "ivec2 aligns to 8");
        assertEquals(1160, l.offsetOf("afterglowJitter"), "vec2 aligns to 8");
        assertEquals(1168, l.offsetOf("heldBlockLightValue"));
        assertEquals(1172, l.offsetOf("heldBlockLightValue2"));
        assertEquals(1200, l.offsetOf("afterglowCustom0"), "vec4 aligns to 16; the pool follows every named member");
        assertEquals(1200 + 64 * 16, l.size());
    }

    @Test
    void knowsItsMembers() {
        assertTrue(UniformLayout.STANDARD.has("frameTimeCounter"));
        assertTrue(UniformLayout.STANDARD.has("moonPhase"));
        assertFalse(UniformLayout.STANDARD.has("heldItemId"));
        assertTrue(UniformLayout.STANDARD.readAsGlobal("heldBlockLightValue"));
    }

    @Test
    void writesTheLightOfWhatIsHeld() {
        Vector3f v = new Vector3f(1, 2, 3);
        Matrix4f m = new Matrix4f();
        FrameState s = new FrameState(1920f, 1080f, 1920f / 1080f, 0.05f, 256f, 42, 0.016f, 12.5f, 6000, 3, 0.25f, 0.5f, 1,
            64f, 0.25f, v, v, v, v, v, v, v, v, m, m, m, m, m, m,
            8f, 136f, 0.75f, 192f, new Vector2i(32, 240), new Vector2f(31.6f, 200.4f), 0.4f, 0.9f, 1f, 0.25f, 0.02f, m, m, m, m, 1f, 0f, 1f, 0f, m, m, new Vector2f(0.25f, -0.5f), m, 1234.5f,
            new GameValues(0f, 0f, 0f, 0, 0, 0f, 0, 0, 0, 14, 15));
        ByteBuffer buf = ByteBuffer.allocate(UniformLayout.STANDARD.size()).order(ByteOrder.LITTLE_ENDIAN);
        UniformLayout.STANDARD.write(s, buf);
        assertEquals(14, buf.getInt(UniformLayout.STANDARD.offsetOf("heldBlockLightValue")));
        assertEquals(15, buf.getInt(UniformLayout.STANDARD.offsetOf("heldBlockLightValue2")));
    }

    @Test
    void writesTheThundersStrength() {
        Vector3f v = new Vector3f(1, 2, 3);
        Matrix4f m = new Matrix4f();
        FrameState s = new FrameState(1920f, 1080f, 1920f / 1080f, 0.05f, 256f, 42, 0.016f, 12.5f, 6000, 3, 0.25f, 0.5f, 1,
            64f, 0.25f, v, v, v, v, v, v, v, v, m, m, m, m, m, m,
            8f, 136f, 0.75f, 192f, new Vector2i(32, 240), new Vector2f(31.6f, 200.4f), 0.4f, 0.9f, 1f, 0.25f, 0.02f, m, m, m, m, 1f, 0f, 1f, 0f, m, m, new Vector2f(0.25f, -0.5f), m, 1234.5f,
            new GameValues(0f, 0f, 0f, 0, 0, 0f, 0, 0, 0, 0, 0, 0.75f));
        ByteBuffer buf = ByteBuffer.allocate(UniformLayout.STANDARD.size()).order(ByteOrder.LITTLE_ENDIAN);
        UniformLayout.STANDARD.write(s, buf);
        assertEquals(0.75f, buf.getFloat(UniformLayout.STANDARD.offsetOf("thunderStrength")));
        assertTrue(UniformLayout.STANDARD.offsetOf("thunderStrength") > UniformLayout.STANDARD.offsetOf("heldBlockLightValue2"),
            "appended: no earlier member moves");
    }

    @Test
    void declaresTheHeldBlockIds() {
        UniformLayout l = UniformLayout.STANDARD;
        assertEquals(1184, l.offsetOf("afterglowHeldBlockId"), "after thunder and the world clock");
        assertEquals(1188, l.offsetOf("afterglowHeldBlockId2"));
        assertTrue(l.readAsGlobal("afterglowHeldBlockId"));
        assertTrue(l.readAsGlobal("afterglowHeldBlockId2"));
        Vector3f v = new Vector3f(1, 2, 3);
        Matrix4f m = new Matrix4f();
        FrameState s = new FrameState(1920f, 1080f, 1920f / 1080f, 0.05f, 256f, 42, 0.016f, 12.5f, 6000, 3, 0.25f, 0.5f, 1,
            64f, 0.25f, v, v, v, v, v, v, v, v, m, m, m, m, m, m,
            8f, 136f, 0.75f, 192f, new Vector2i(32, 240), new Vector2f(31.6f, 200.4f), 0.4f, 0.9f, 1f, 0.25f, 0.02f, m, m, m, m, 1f, 0f, 1f, 0f, m, m, new Vector2f(0.25f, -0.5f), m, 1234.5f,
            new GameValues(0f, 0f, 0f, 0, 0, 0f, 0, 0, 0, 14, 15, 21, 0));
        ByteBuffer buf = ByteBuffer.allocate(l.size()).order(ByteOrder.LITTLE_ENDIAN);
        l.write(s, buf);
        assertEquals(21, buf.getInt(l.offsetOf("afterglowHeldBlockId")), "a soul torch in the main hand");
        assertEquals(0, buf.getInt(l.offsetOf("afterglowHeldBlockId2")));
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

    @Test
    void writesTheSliceFiveUniforms() {
        UniformLayout l = UniformLayout.STANDARD;
        ByteBuffer buf = ByteBuffer.allocate(l.size()).order(ByteOrder.LITTLE_ENDIAN);
        l.write(sample(), buf);
        assertEquals(8f, buf.getFloat(l.offsetOf("fogStart")));
        assertEquals(136f, buf.getFloat(l.offsetOf("fogEnd")));
        assertEquals(1f, buf.getFloat(l.offsetOf("fogDensity")));
        assertEquals(1f / 128f, buf.getFloat(l.offsetOf("fogScale")), 1e-7f);
        assertEquals(0.75f, buf.getFloat(l.offsetOf("screenBrightness")));
        assertEquals(192f, buf.getFloat(l.offsetOf("cloudHeight")));
        assertEquals(0.4f, buf.getFloat(l.offsetOf("rainFactor")));
        assertEquals(0.9f, buf.getFloat(l.offsetOf("eyeBrightnessM")));
        assertEquals(1f, buf.getFloat(l.offsetOf("eyeBrightnessM2")));
        // isEyeInWater is 1 in the sample, so the eye is never "in a cave".
        assertEquals(0f, buf.getFloat(l.offsetOf("isEyeInCave")));
        assertEquals(0.02f, buf.getFloat(l.offsetOf("frameTimeSmooth")));
        assertEquals(0f, buf.getFloat(l.offsetOf("framemod2")));
        assertEquals(2f, buf.getFloat(l.offsetOf("framemod4")));
        assertEquals(2f, buf.getFloat(l.offsetOf("framemod8")));
        assertEquals(42f, buf.getFloat(l.offsetOf("framemod600")));
        assertEquals(32, buf.getInt(l.offsetOf("eyeBrightness")));
        assertEquals(240, buf.getInt(l.offsetOf("eyeBrightness") + 4));
        assertEquals(32, buf.getInt(l.offsetOf("eyeBrightnessSmooth")), "31.6 rounds to 32");
        assertEquals(200, buf.getInt(l.offsetOf("eyeBrightnessSmooth") + 4));
        assertTrue(l.glslBlock().contains("    ivec2 afterglow_u_eyeBrightness;\n"));
    }

    @Test
    void shadowMatricesAreAppendedAfterEverythingElse() {
        UniformLayout l = UniformLayout.STANDARD;
        int afterEyeBrightness = l.offsetOf("eyeBrightnessSmooth") + 8;
        assertEquals((afterEyeBrightness + 15) / 16 * 16, l.offsetOf("shadowModelView"));
        assertEquals(l.offsetOf("shadowModelView") + 64, l.offsetOf("shadowModelViewInverse"));
        assertEquals(l.offsetOf("shadowModelView") + 128, l.offsetOf("shadowProjection"));
        assertEquals(l.offsetOf("shadowModelView") + 192, l.offsetOf("shadowProjectionInverse"));
        assertTrue(l.glslBlock().contains("mat4 afterglow_u_shadowProjectionInverse;"));
    }

    @Test
    void theJitterIsAVec2() {
        UniformLayout l = UniformLayout.STANDARD;
        ByteBuffer buf = ByteBuffer.allocate(l.size()).order(ByteOrder.LITTLE_ENDIAN);
        l.write(sample(), buf);
        int at = l.offsetOf("afterglowJitter");
        assertEquals(0, at % 8, "std140 aligns a vec2 to 8 bytes");
        assertEquals(0.25f, buf.getFloat(at));
        assertEquals(-0.5f, buf.getFloat(at + 4));
        assertTrue(l.glslBlock().contains("vec2 "), l.glslBlock());
    }

    @Test
    void writeViewSizeChangesOnlyTheSize() {
        UniformLayout l = UniformLayout.STANDARD;
        ByteBuffer buf = ByteBuffer.allocate(l.size()).order(ByteOrder.LITTLE_ENDIAN);
        l.write(sample(), buf);
        float near = buf.getFloat(l.offsetOf("near"));
        l.writeViewSize(buf, 3840f, 1600f);
        assertEquals(3840f, buf.getFloat(l.offsetOf("viewWidth")));
        assertEquals(1600f, buf.getFloat(l.offsetOf("viewHeight")));
        assertEquals(3840f / 1600f, buf.getFloat(l.offsetOf("aspectRatio")), 1e-6f);
        assertEquals(near, buf.getFloat(l.offsetOf("near")));
    }
}
