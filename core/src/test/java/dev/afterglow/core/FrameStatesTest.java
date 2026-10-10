package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class FrameStatesTest {
    static final float FOV = (float) Math.toRadians(70);
    static final float ASPECT = 16f / 9f;
    static final Matrix4f LEGACY = new Matrix4f().setPerspective(FOV, ASPECT, 0.05f, 256f, false);

    static void assertMatrixEquals(Matrix4f expected, Matrix4f actual) {
        assertTrue(expected.equals(actual, 1e-4f), "expected\n" + expected + "but was\n" + actual);
    }

    @Test
    void reversedZeroToOneProjectionConvertsToLegacy() {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        DepthConvention c = DepthConvention.detect(vanilla, true);
        assertMatrixEquals(LEGACY, c.toLegacyProjection(vanilla, new Matrix4f()));
        assertEquals(-1f, c.depthScale());
        assertEquals(1f, c.depthOffset());
    }

    @Test
    void standardZeroToOneProjectionConvertsToLegacy() {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 0.05f, 256f, true);
        DepthConvention c = DepthConvention.detect(vanilla, true);
        assertMatrixEquals(LEGACY, c.toLegacyProjection(vanilla, new Matrix4f()));
        assertEquals(1f, c.depthScale());
        assertEquals(0f, c.depthOffset());
    }

    @Test
    void legacyProjectionIsLeftAlone() {
        DepthConvention c = DepthConvention.detect(LEGACY, false);
        assertMatrixEquals(LEGACY, c.toLegacyProjection(LEGACY, new Matrix4f()));
        assertEquals(1f, c.depthScale());
    }

    @Test
    void reversedMinusOneToOneProjectionConvertsToLegacy() {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, false);
        DepthConvention c = DepthConvention.detect(vanilla, false);
        assertMatrixEquals(LEGACY, c.toLegacyProjection(vanilla, new Matrix4f()));
        assertEquals(-1f, c.depthScale());
        assertEquals(1f, c.depthOffset());
    }

    @Test
    void convertedDepthMatchesLegacyDepthForAPoint() {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        DepthConvention c = DepthConvention.detect(vanilla, true);
        Vector4f p = new Vector4f(1, 2, -30, 1);
        Vector4f v = vanilla.transform(new Vector4f(p));
        Vector4f l = LEGACY.transform(new Vector4f(p));
        float vanillaDepth = v.z / v.w;
        float legacyDepth = l.z / l.w * 0.5f + 0.5f;
        assertEquals(legacyDepth, vanillaDepth * c.depthScale() + c.depthOffset(), 1e-5f);
    }

    @Test
    void celestialAngleAtNoonAndMidnight() {
        assertEquals(0f, Celestial.celestialAngle(6000), 1e-6f);
        assertEquals(0.5f, Celestial.celestialAngle(18000), 1e-6f);
        assertEquals(0.25f, Celestial.sunAngle(0f), 1e-6f);
        assertEquals(0.75f, Celestial.sunAngle(0.5f), 1e-6f);
        assertEquals(0.05f, Celestial.sunAngle(0.8f), 1e-6f);
    }

    @Test
    void sunIsOverheadAtNoonAndBelowAtMidnight() {
        Vector3f noon = Celestial.sunDirection(new Matrix4f(), 0f, new Vector3f());
        assertTrue(noon.equals(new Vector3f(0, 100, 0), 1e-3f), noon.toString());
        Vector3f midnight = Celestial.sunDirection(new Matrix4f(), 0.5f, new Vector3f());
        assertTrue(midnight.equals(new Vector3f(0, -100, 0), 1e-3f), midnight.toString());
    }

    @Test
    void sunSetsTowardsNegativeX() {
        Vector3f dusk = Celestial.sunDirection(new Matrix4f(), 0.25f, new Vector3f());
        assertTrue(dusk.equals(new Vector3f(-100, 0, 0), 1e-3f), dusk.toString());
    }

    static FrameInputs inputs(Vector3f camera, int frame) {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        return new FrameInputs(1920, 1080, vanilla, true, new Matrix4f().rotateY(1f), camera, 256f, 30000L, 0.5f, 1,
            frame, 0.016f, 2f);
    }

    @Test
    void computesAFrameState() {
        FrameState s = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        assertEquals(1920f, s.viewWidth());
        assertEquals(1920f / 1080f, s.aspectRatio(), 1e-6f);
        assertEquals(0.05f, s.near(), 1e-4f);
        assertEquals(256f, s.far());
        assertEquals(6000, s.worldTime());
        assertEquals(1, s.worldDay());
        assertEquals(64f, s.eyeAltitude());
        assertEquals(0.5f, s.rainStrength());
        assertEquals(1, s.isEyeInWater());
        assertEquals(7, s.frameCounter());
        assertMatrixEquals(LEGACY, new Matrix4f(s.gbufferProjection()));
        assertMatrixEquals(new Matrix4f(), new Matrix4f(s.gbufferProjection()).mul(s.gbufferProjectionInverse()));
        assertMatrixEquals(new Matrix4f(), new Matrix4f(s.gbufferModelView()).mul(s.gbufferModelViewInverse()));
        // noon: sun is the shadow light, and the sky is bright
        assertEquals(s.sunPosition(), s.shadowLightPosition());
        assertTrue(s.skyColor().z() > 0.9f);
        // first frame: previous values equal current values
        assertEquals(s.cameraPosition(), s.previousCameraPosition());
        assertMatrixEquals(new Matrix4f(s.gbufferModelView()), new Matrix4f(s.gbufferPreviousModelView()));
    }

    @Test
    void carriesThePreviousFrameForward() {
        FrameState first = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        FrameState second = FrameStates.compute(inputs(new Vector3f(5, 64, 3), 8), first);
        assertEquals(new Vector3f(1, 64, 3), second.previousCameraPosition());
        assertEquals(new Vector3f(5, 64, 3), second.cameraPosition());
    }
}
