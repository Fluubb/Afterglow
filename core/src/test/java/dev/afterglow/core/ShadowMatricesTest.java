package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class ShadowMatricesTest {
    static final Vector3f ORIGIN = new Vector3f();

    static ShadowSettings settings(float distance, float sunPathRotation, float interval) {
        return new ShadowSettings(1024, distance, sunPathRotation, interval, -1f, false,
            BufferFormat.RGBA8_UNORM, BufferFormat.RGBA8_UNORM);
    }

    /** World-space direction to whichever of sun and moon lights the scene, as FrameStates chooses it. */
    static Vector3f lightDirection(float celestialAngle, float sunPathRotation) {
        Vector3f sun = Celestial.sunDirection(new Matrix4f(), celestialAngle, sunPathRotation, new Vector3f());
        return (Celestial.sunAngle(celestialAngle) < 0.5f ? sun : sun.negate()).normalize();
    }

    @Test
    void theLightLooksDownItsOwnDirectionAllDayAndNight() {
        for (float rotation : new float[] {0f, -40f, 30f}) {
            for (float angle : new float[] {0f, 0.1f, 0.2f, 0.3f, 0.45f, 0.6f, 0.9f}) {
                ShadowMatrices m = ShadowMatrices.compute(angle, settings(160f, rotation, 0f), ORIGIN);
                Vector3f inView = m.modelView().transformDirection(lightDirection(angle, rotation), new Vector3f());
                // The light is behind the shadow camera, which looks down -z.
                assertTrue(inView.equals(new Vector3f(0, 0, 1), 1e-4f), "angle " + angle + " rotation " + rotation + ": " + inView);
            }
        }
    }

    @Test
    void atNoonThePlayerIsAHundredBlocksInFrontOfTheLight() {
        ShadowMatrices m = ShadowMatrices.compute(0f, settings(160f, 0f, 0f), ORIGIN);
        Vector4f player = m.modelView().transform(new Vector4f(0, 0, 0, 1));
        assertEquals(-100f, player.z, 1e-3f);
        Vector4f above = m.modelView().transform(new Vector4f(0, 10, 0, 1));
        assertEquals(-90f, above.z, 1e-3f);
    }

    @Test
    void theProjectionCoversShadowDistanceEachWay() {
        ShadowMatrices m = ShadowMatrices.compute(0f, settings(96f, 0f, 0f), ORIGIN);
        Vector4f edge = m.projection().transform(new Vector4f(96f, -96f, -100f, 1f));
        assertEquals(1f, edge.x / edge.w, 1e-5f);
        assertEquals(-1f, edge.y / edge.w, 1e-5f);
        // Legacy convention: the near plane maps to -1 and the far plane to 1.
        assertEquals(-1f, m.projection().transform(new Vector4f(0, 0, -0.05f, 1)).z, 1e-4f);
        assertEquals(1f, m.projection().transform(new Vector4f(0, 0, -256f, 1)).z, 1e-4f);
    }

    @Test
    void inversesUndoTheirMatrices() {
        ShadowMatrices m = ShadowMatrices.compute(0.13f, settings(192f, -40f, 2f), new Vector3f(12.3f, 70.9f, -5.2f));
        Matrix4f identity = new Matrix4f();
        assertTrue(new Matrix4f(m.modelView()).mul(m.modelViewInverse()).equals(identity, 1e-3f));
        assertTrue(new Matrix4f(m.projection()).mul(m.projectionInverse()).equals(identity, 1e-3f));
    }

    @Test
    void theViewOnlyMovesInWholeIntervalsAsTheCameraMoves() {
        ShadowSettings s = settings(160f, 0f, 2f);
        // A world point is camera-relative in the shader: worldPoint - camera.
        Vector3f world = new Vector3f(5f, 64f, 9f);
        Vector3f cameraA = new Vector3f(0.25f, 70f, 0.25f);
        Vector3f cameraB = new Vector3f(0.75f, 70f, 1.40f);
        Vector4f a = ShadowMatrices.compute(0.1f, s, cameraA).modelView()
            .transform(new Vector4f(world.x - cameraA.x, world.y - cameraA.y, world.z - cameraA.z, 1));
        Vector4f b = ShadowMatrices.compute(0.1f, s, cameraB).modelView()
            .transform(new Vector4f(world.x - cameraB.x, world.y - cameraB.y, world.z - cameraB.z, 1));
        // Both cameras are inside the same 2-block cell, so the world point lands on the same place in the map.
        assertTrue(a.equals(b, 1e-3f), a + " vs " + b);
    }

    @Test
    void anIntervalOfZeroMeansNoSnapping() {
        ShadowMatrices m = ShadowMatrices.compute(0f, settings(160f, 0f, 0f), new Vector3f(0.7f, 3.3f, 9.9f));
        assertEquals(-100f, m.modelView().transform(new Vector4f(0, 0, 0, 1)).z, 1e-3f);
    }
}
