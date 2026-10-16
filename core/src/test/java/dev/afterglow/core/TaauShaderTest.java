package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class TaauShaderTest {
    static FrameState frame(Vector3f camera, Matrix4f rotation, int counter, FrameState previous, Vector2f jitter) {
        Matrix4f vanilla = new Matrix4f().setPerspective((float) Math.toRadians(70), 16f / 9f, 256f, 0.05f, true);
        FrameInputs in = new FrameInputs(1920, 1080, vanilla, true, rotation, camera, 256f, 6000L, 0f, 0,
            counter, 0.016f, counter * 0.016f, 0f, 256f, null, 15 * 16, 15 * 16, 1f, 192f, ShadowSettings.DEFAULT, new Matrix4f());
        return FrameStates.compute(in, previous, jitter);
    }

    /** A world point as this frame's jittered legacy NDC. */
    static Vector4f ndc(FrameState s, Vector3f world) {
        Vector4f p = new Vector4f(world.x - s.cameraPosition().x(), world.y - s.cameraPosition().y(), world.z - s.cameraPosition().z(), 1f);
        s.gbufferModelView().transform(p);
        s.gbufferProjection().transform(p);
        return new Vector4f(p.x / p.w, p.y / p.w, p.z / p.w, 1f);
    }

    /** The same point as the previous frame's unjittered NDC, with its clip w. */
    static Vector4f previousNdc(FrameState s, Vector3f world) {
        Vector4f p = new Vector4f(world.x - s.cameraPosition().x(), world.y - s.cameraPosition().y(), world.z - s.cameraPosition().z(), 1f);
        s.gbufferModelView().transform(p);
        s.afterglowUnjitteredProjection().transform(p);
        return new Vector4f(p.x / p.w, p.y / p.w, p.z / p.w, p.w);
    }

    static void assertReprojects(FrameState previous, FrameState current, Vector3f world) {
        Vector4f clip = TaauShader.reprojection(current, previous).transform(ndc(current, world));
        Vector4f expected = previousNdc(previous, world);
        assertEquals(expected.x, clip.x / clip.w, 1e-3f);
        assertEquals(expected.y, clip.y / clip.w, 1e-3f);
        // From NDC (already divided by this frame's w, which is this view depth), w is the previous depth over this one.
        float currentDepth = previousNdc(current, world).w;
        assertEquals(expected.w, clip.w * currentDepth, 1e-2f * expected.w, "w times this depth is the previous view depth");
    }

    @Test
    void aStillCameraFindsTheSamePointUnderADifferentJitter() {
        FrameState a = frame(new Vector3f(10, 70, -5), new Matrix4f(), 1, null, new Vector2f(0.3f, -0.2f));
        FrameState b = frame(new Vector3f(10, 70, -5), new Matrix4f(), 2, a, new Vector2f(-0.4f, 0.1f));
        assertReprojects(a, b, new Vector3f(12, 71, -20));
        assertReprojects(a, b, new Vector3f(-30, 60, -90));
    }

    @Test
    void aMovingAndTurningCameraFindsWhereThePointWas() {
        FrameState a = frame(new Vector3f(10, 70, -5), new Matrix4f().rotateY(0.2f), 1, null, new Vector2f(0.3f, -0.2f));
        FrameState b = frame(new Vector3f(10.4f, 70.1f, -5.6f), new Matrix4f().rotateY(0.23f).rotateX(0.05f), 2, a, new Vector2f(-0.4f, 0.1f));
        assertReprojects(a, b, new Vector3f(5, 72, -25));
        assertReprojects(a, b, new Vector3f(20, 66, -60));
    }

    @Test
    void theConfigHasTheLayoutTheShaderDeclares() {
        FrameState a = frame(new Vector3f(), new Matrix4f(), 1, null, new Vector2f());
        FrameState b = frame(new Vector3f(), new Matrix4f(), 2, a, new Vector2f(0.5f, -0.25f));
        ByteBuffer buf = ByteBuffer.allocate(TaauShader.CONFIG_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        Matrix4f r = TaauShader.reprojection(b, a);
        TaauShader.writeConfig(buf, r, b, 3840, 2160, 0.9f, 0.25f);
        assertEquals(r.m00(), buf.getFloat(0));
        assertEquals(b.gbufferProjectionInverse().m00(), buf.getFloat(64));
        assertEquals(0.5f / 1920f, buf.getFloat(128), 1e-9f);     // jitter in UV
        assertEquals(-0.25f / 1080f, buf.getFloat(132), 1e-9f);
        assertEquals(1920f, buf.getFloat(144));
        assertEquals(1f / 1080f, buf.getFloat(156), 1e-9f);
        assertEquals(3840f, buf.getFloat(160));
        assertEquals(1f / 2160f, buf.getFloat(172), 1e-9f);
        assertEquals(0.9f, buf.getFloat(176));
        assertEquals(0.25f, buf.getFloat(180));
    }

    @Test
    void theDisocclusionTestReadsUnfilteredDepth() {
        // A filtered read blends foreground and sky depth at every edge while the camera moves, and would drop the
        // history exactly where anti-aliasing matters; the four nearest texels are read as they are instead.
        assertTrue(TaauShader.RESOLVE_FRAGMENT.contains("texelFetch(HistorySampler"), "history depth from texelFetch");
        assertFalse(TaauShader.RESOLVE_FRAGMENT.contains("history.a"), "no filtered history depth");
    }

    @Test
    void bothStagesCompile() {
        try (ShadercValidator validator = new ShadercValidator()) {
            assertEquals(Optional.empty(), validator.validate(TaauShader.RESOLVE_FRAGMENT, Stage.FRAGMENT, "taau resolve"));
            assertEquals(Optional.empty(), validator.validate(TaauShader.SHARPEN_FRAGMENT, Stage.FRAGMENT, "taau sharpen"));
        }
    }
}
