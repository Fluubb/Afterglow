package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix4f;
import org.joml.Vector2i;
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
        return inputs(camera, frame, 0.016f, 240, null);
    }

    static FrameInputs inputs(Vector3f camera, int frame, float frameTime, int skyLight, Vector3f fogColor) {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        return new FrameInputs(1920, 1080, vanilla, true, new Matrix4f().rotateY(1f), camera, 256f, 30000L, 0.5f, 0,
            frame, frameTime, 2f, 8f, 136f, fogColor, 32, skyLight, 0.75f, 192f, null);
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
        assertEquals(0, s.isEyeInWater());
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
    void viewBobbingIsPartOfTheViewNotTheProjection() {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        Matrix4f rotation = new Matrix4f().rotateY(1f);
        Matrix4f bob = new Matrix4f().translate(0.03f, -0.02f, 0f).rotateZ(0.01f).rotateX(0.02f);
        FrameState s = FrameStates.compute(new FrameInputs(1920, 1080, vanilla, true, rotation, new Vector3f(), 256f, 30000L,
            0f, 0, 1, 0.016f, 2f, 8f, 136f, null, 32, 240, 0.75f, 192f, null, bob), null);
        assertMatrixEquals(LEGACY, new Matrix4f(s.gbufferProjection()));
        assertMatrixEquals(new Matrix4f(bob).mul(rotation), new Matrix4f(s.gbufferModelView()));
        assertMatrixEquals(new Matrix4f(), new Matrix4f(s.afterglowViewBob()).mul(s.afterglowViewBobInverse()));
        // A point lands on the same pixel through the pack's matrices as through the ones the game draws with.
        Vector4f world = new Vector4f(3, -2, 10, 1);
        Vector4f drawn = new Matrix4f(vanilla).mul(bob).mul(rotation).transform(new Vector4f(world));
        Vector4f pack = new Matrix4f(s.gbufferProjection()).mul(s.gbufferModelView()).transform(new Vector4f(world));
        assertEquals(drawn.x / drawn.w, pack.x / pack.w, 1e-4f);
        assertEquals(drawn.y / drawn.w, pack.y / pack.w, 1e-4f);
        // The sun is in the same view space as everything else.
        FrameState still = FrameStates.compute(inputs(new Vector3f(), 1), null);
        assertNotEquals(still.upPosition(), s.upPosition());
        assertEquals(new Matrix4f(bob).mul(rotation).transformDirection(new Vector3f(0, 100, 0)), s.upPosition());
    }

    @Test
    void carriesThePreviousFrameForward() {
        FrameState first = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        FrameState second = FrameStates.compute(inputs(new Vector3f(5, 64, 3), 8), first);
        assertEquals(new Vector3f(1, 64, 3), second.previousCameraPosition());
        assertEquals(new Vector3f(5, 64, 3), second.cameraPosition());
    }

    @Test
    void fogLightAndBrightnessInputsReachTheState() {
        FrameState s = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        assertEquals(8f, s.fogStart());
        assertEquals(136f, s.fogEnd());
        assertEquals(1f / 128f, s.fogScale(), 1e-7f);
        assertEquals(0.75f, s.screenBrightness());
        assertEquals(192f, s.cloudHeight());
        assertEquals(new Vector2i(32, 240), new Vector2i(s.eyeBrightness()));
        // The first frame has nothing to ease from: every smoothed value starts at its target.
        assertEquals(new Vector2i(32, 240), s.eyeBrightnessSmooth());
        assertEquals(1f, s.eyeBrightnessM(), 1e-6f);
        assertEquals(1f, s.eyeBrightnessM2(), 1e-6f);
        assertEquals(0.5f, s.rainFactor(), 1e-6f);
        assertEquals(0.016f, s.frameTimeSmooth(), 1e-6f);
        assertEquals(0f, s.isEyeInCave(), 1e-6f, "above y 5 the cave test reads full light");
    }

    @Test
    void smoothedValuesEaseTowardsTheirTargetAndNeverPastIt() {
        Vector3f camera = new Vector3f(1, 64, 3);
        FrameState bright = FrameStates.compute(inputs(camera, 0), null);
        // One second later the sky light has dropped to nothing.
        FrameState s = FrameStates.compute(inputs(camera, 1, 1f, 0, null), bright);
        assertEquals(new Vector2i(32, 0), new Vector2i(s.eyeBrightness()), "the raw value changes at once");
        assertEquals((float) Math.exp(-1.0 / 5.0), s.eyeBrightnessM(), 1e-4f, "one second into a five second fade");
        assertEquals((float) Math.exp(-1.0 / 2.0), s.eyeBrightnessM2(), 1e-4f, "one second into a two second fade");
        int smoothSky = s.eyeBrightnessSmooth().y();
        assertTrue(smoothSky > 0 && smoothSky < 240, "between the old and the new value: " + smoothSky);
        FrameState later = s;
        for (int i = 0; i < 200; i++) {
            later = FrameStates.compute(inputs(camera, 2 + i, 1f, 0, null), later);
            assertTrue(later.eyeBrightnessM() >= 0f);
        }
        assertEquals(0f, later.eyeBrightnessM(), 1e-4f);
        assertEquals(0, later.eyeBrightnessSmooth().y());
    }

    @Test
    void wetnessSoaksWithAThirtySecondHalfLifeAndDriesFaster() {
        Vector3f camera = new Vector3f(1, 64, 3);
        FrameState first = FrameStates.compute(inputs(camera, 0), null);
        assertEquals(0.5f, first.wetness(), 1e-6f, "the first frame starts at the rain");
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        FrameState soaked = first;
        for (int i = 1; i <= 30; i++) {
            soaked = FrameStates.compute(new FrameInputs(1920, 1080, vanilla, true, new Matrix4f().rotateY(1f), camera, 256f,
                30000L, 1f, 0, i, 1f, 2f, 8f, 136f, null, 32, 240, 0.75f, 192f, null), soaked);
        }
        assertEquals(1f, soaked.rainStrength(), 1e-6f, "rainStrength itself does not wait");
        assertEquals(0.75f, soaked.wetness(), 1e-3f, "thirty seconds of rain close half the gap");
        FrameState drying = soaked;
        for (int i = 31; i <= 40; i++) {
            drying = FrameStates.compute(new FrameInputs(1920, 1080, vanilla, true, new Matrix4f().rotateY(1f), camera, 256f,
                30000L, 0f, 0, i, 1f, 2f, 8f, 136f, null, 32, 240, 0.75f, 192f, null), drying);
        }
        assertEquals(0.375f, drying.wetness(), 1e-3f, "ten dry seconds halve it");
    }

    @Test
    void theEyeIsInACaveOnlyWhenLowDarkAndOutOfWater() {
        FrameState dark = FrameStates.compute(inputs(new Vector3f(1, 2, 3), 0, 0.016f, 0, null), null);
        assertEquals(1f, dark.isEyeInCave(), 1e-6f);
        FrameState lit = FrameStates.compute(inputs(new Vector3f(1, 2, 3), 0, 0.016f, 240, null), null);
        assertEquals(0f, lit.isEyeInCave(), 1e-6f);
    }

    @Test
    void theGameFogColourReplacesTheDaylightApproximation() {
        Vector3f camera = new Vector3f(1, 64, 3);
        FrameState approximated = FrameStates.compute(inputs(camera, 0), null);
        FrameState real = FrameStates.compute(inputs(camera, 0, 0.016f, 240, new Vector3f(0.1f, 0.2f, 0.3f)), null);
        assertTrue(new Vector3f(real.fogColor()).equals(new Vector3f(0.1f, 0.2f, 0.3f), 1e-6f));
        assertFalse(new Vector3f(approximated.fogColor()).equals(new Vector3f(0.1f, 0.2f, 0.3f), 1e-3f));
        assertTrue(new Vector3f(real.skyColor()).equals(new Vector3f(approximated.skyColor()), 1e-6f), "skyColor is not changed");
    }

    @Test
    void sunPathRotationTiltsTheSunSideways() {
        Vector3f noon = Celestial.sunDirection(new Matrix4f(), 0f, -40f, new Vector3f());
        // Tilted about the east-west axis the sun travels along: noon is no longer straight up.
        assertEquals(100f * (float) Math.cos(Math.toRadians(40)), noon.y, 1e-2f);
        assertEquals(100f, noon.length(), 1e-2f);
        assertTrue(Math.abs(noon.z) > 60f, noon.toString());
    }

    @Test
    void frameStateCarriesTheShadowMatrices() {
        FrameState s = FrameStates.compute(inputs(new Vector3f(1, 64, 1), 0), null);
        ShadowMatrices expected = ShadowMatrices.compute(Celestial.celestialAngle(30000L), ShadowSettings.DEFAULT,
            new Vector3f(1, 64, 1));
        assertMatrixEquals(expected.modelView(), new Matrix4f(s.shadowModelView()));
        assertMatrixEquals(expected.projection(), new Matrix4f(s.shadowProjection()));
        assertMatrixEquals(expected.modelViewInverse(), new Matrix4f(s.shadowModelViewInverse()));
        assertMatrixEquals(expected.projectionInverse(), new Matrix4f(s.shadowProjectionInverse()));
    }

    @Test
    void theJitterMovesTheProjectionAndIsKeptUnjitteredBeside() {
        FrameState plain = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        FrameState jittered = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null, new org.joml.Vector2f(0.25f, -0.5f));
        assertEquals(new org.joml.Vector2f(0.25f, -0.5f), jittered.afterglowJitter());
        assertMatrixEquals(new Matrix4f(plain.gbufferProjection()), new Matrix4f(jittered.afterglowUnjitteredProjection()));
        Matrix4f expected = Jitter.apply(new Matrix4f(plain.gbufferProjection()), 0.5f / 1920f, -1f / 1080f);
        assertMatrixEquals(expected, new Matrix4f(jittered.gbufferProjection()));
        assertMatrixEquals(expected.invert(new Matrix4f()), new Matrix4f(jittered.gbufferProjectionInverse()));
        assertEquals(plain.near(), jittered.near(), 1e-6f);
    }

    @Test
    void withoutJitterBothProjectionsAreTheSame() {
        FrameState s = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        assertEquals(new org.joml.Vector2f(), s.afterglowJitter());
        assertMatrixEquals(new Matrix4f(s.gbufferProjection()), new Matrix4f(s.afterglowUnjitteredProjection()));
    }

    @Test
    void thePreviousProjectionIsLastFramesJitteredOne() {
        FrameState first = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null, new org.joml.Vector2f(0.25f, 0.25f));
        FrameState second = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 8), first, new org.joml.Vector2f(-0.25f, 0.1f));
        assertMatrixEquals(new Matrix4f(first.gbufferProjection()), new Matrix4f(second.gbufferPreviousProjection()));
    }

    @Test
    void worldSecondsRunSmoothlyWithinATick() {
        assertEquals(300.016f, FrameStates.smoothWorldSeconds(300.0, 6000L, 6000L, 0.016f), 1e-4f);
        // The clock moves on a tick: still smooth.
        assertEquals(300.056f, FrameStates.smoothWorldSeconds(300.04, 6000L, 6001L, 0.016f), 1e-4f);
    }

    @Test
    void worldSecondsHoldWhenTheClockStops() {
        // doDaylightCycle off: the tick never moves, so the clouds stay at most one tick ahead and then hold.
        double t = 300.04;
        for (int i = 0; i < 100; i++) {
            t = FrameStates.smoothWorldSeconds(t, 6000L, 6000L, 0.016f);
        }
        assertEquals(300.05, t, 2e-3);
    }

    @Test
    void worldSecondsRunStraightOnThroughATimeCommand() {
        // From noon to dusk and back to dawn: the clouds' clock does not jump.
        double t = FrameStates.smoothWorldSeconds(300.0, 6000L, 18000L, 0.016f);
        assertEquals(300.016, t, 1e-4);
        // And from then on it keeps pace with the clock, the jump carried.
        double u = FrameStates.smoothWorldSeconds(t, 18000L, 18001L, 0.05f);
        assertEquals(300.066, u, 1e-3);
        for (int i = 0; i < 100; i++) {
            u = FrameStates.smoothWorldSeconds(u, 18001L, 18001L, 0.016f);
        }
        assertTrue(u < 300.11, "holds while the clock stands: " + u);
        double back = FrameStates.smoothWorldSeconds(u, 18001L, 0L, 0.016f);
        assertEquals(u + 0.016, back, 1e-4);
    }

    @Test
    void worldSecondsRepeatEveryHundredDays() {
        assertEquals(300.0f, FrameStates.smoothWorldSeconds(null, 0L, 100L * 24000L + 6000L, 0.016f), 1e-4f);
        // Running over the end of the hundred days: round to the start, not a jump carried.
        long last = 100L * 24000L - 1;
        double t = FrameStates.smoothWorldSeconds(last / 20.0 + 0.04, last, last + 1, 0.016f);
        assertEquals(0.006, t, 1e-4);
        assertEquals(0.056, FrameStates.smoothWorldSeconds(t, last + 1, last + 2, 0.05f), 1e-3);
    }

    @Test
    void worldSecondsKeepEveryFrameLateInTheCycle() {
        // Day 99 of the hundred: past 100 000 seconds, where a float can no longer add a 240 Hz frame.
        double start = 99 * 1200.0 + 300.0;
        long dayTime = 99L * 24000L + 6000L;
        double t = FrameStates.smoothWorldSeconds(start, dayTime, dayTime, 0.004f);
        assertEquals(start + 0.004, t, 1e-6);
        assertEquals(start + 0.008, FrameStates.smoothWorldSeconds(t, dayTime, dayTime, 0.004f), 1e-6);
    }

    @Test
    void computeCarriesTheCloudsThroughATimeCommand() {
        FrameState first = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null, new org.joml.Vector2f());
        assertEquals(first.worldDay() * 1200.0 + first.worldTime() / 20.0, first.afterglowWorldSeconds(), 1e-6);
    }
}
