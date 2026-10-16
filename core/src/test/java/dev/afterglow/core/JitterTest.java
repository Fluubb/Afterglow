package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class JitterTest {
    @Test
    void haltonStartsAsTheTextbookSays() {
        assertEquals(0.5f, Jitter.halton(1, 2), 1e-6f);
        assertEquals(0.25f, Jitter.halton(2, 2), 1e-6f);
        assertEquals(0.75f, Jitter.halton(3, 2), 1e-6f);
        assertEquals(1f / 3f, Jitter.halton(1, 3), 1e-6f);
        assertEquals(2f / 3f, Jitter.halton(2, 3), 1e-6f);
        assertEquals(1f / 9f, Jitter.halton(3, 3), 1e-6f);
    }

    @Test
    void offsetsStayInsideOnePixelAndRepeatEverySixteenFrames() {
        Vector2f a = new Vector2f();
        Vector2f b = new Vector2f();
        for (int frame = 0; frame < 64; frame++) {
            Jitter.offset(frame, a);
            assertTrue(a.x >= -0.5f && a.x < 0.5f && a.y >= -0.5f && a.y < 0.5f, frame + ": " + a);
            Jitter.offset(frame + Jitter.SAMPLES, b);
            assertEquals(a, b);
        }
        assertEquals(new Vector2f(0f, 1f / 3f - 0.5f), Jitter.offset(0, a));
    }

    @Test
    void offsetsCoverThePixelEvenly() {
        // Over one cycle the mean is near the pixel centre: no steady shift of the picture.
        Vector2f sum = new Vector2f();
        Vector2f o = new Vector2f();
        for (int frame = 0; frame < Jitter.SAMPLES; frame++) {
            sum.add(Jitter.offset(frame, o));
        }
        assertEquals(0f, sum.x / Jitter.SAMPLES, 0.05f);
        assertEquals(0f, sum.y / Jitter.SAMPLES, 0.05f);
    }

    @Test
    void pixelsBecomeNormalisedDeviceUnits() {
        assertEquals(new Vector2f(0.5f / 960f * 2f, -0.25f / 540f * 2f),
            Jitter.toNdc(new Vector2f(0.5f, -0.25f), 960, 540, new Vector2f()));
    }

    @Test
    void applyMovesEveryPointByTheOffsetAfterTheDivide() {
        Matrix4f projection = new Matrix4f().setPerspective(1.2f, 16f / 9f, 0.05f, 256f, false);
        Matrix4f jittered = Jitter.apply(new Matrix4f(projection), 0.01f, -0.02f);
        for (Vector4f p : new Vector4f[] {new Vector4f(1, 2, -5, 1), new Vector4f(-30, 4, -120, 1)}) {
            Vector4f a = projection.transform(new Vector4f(p));
            Vector4f b = jittered.transform(new Vector4f(p));
            assertEquals(a.x / a.w + 0.01f, b.x / b.w, 1e-5f);
            assertEquals(a.y / a.w - 0.02f, b.y / b.w, 1e-5f);
            assertEquals(a.z / a.w, b.z / b.w, 1e-6f);
        }
    }
}
