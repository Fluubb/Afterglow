package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.Optional;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

class HandDepthTest {
    @Test
    void theHandLandsInTheRangeLoadersGiveIt() {
        assertEquals(0.4375f, HandDepth.map(0f), 0f);
        assertEquals(0.5625f, HandDepth.map(1f), 0f);
        assertEquals(0.5f, HandDepth.map(0.5f), 0f);
        // Packs compare with 0.56, a little inside the far end of the range, as they do on OptiFine and Iris:
        // a hand is never that deep in its own pass.
        assertTrue(HandDepth.map(0.9f) < 0.56f);
    }

    @Test
    void aPixelTheHandDidNotTouchReadsAsFarInBothConventions() {
        // The game clears the hand's depth to its far value: 1 with ordinary depth, 0 with reversed depth.
        Matrix4f ordinary = new Matrix4f().perspective(1.2f, 1.5f, 0.05f, 100f, true);
        DepthConvention o = DepthConvention.detect(ordinary, true);
        assertEquals(1f, 1f * o.depthScale() + o.depthOffset(), 0f);
        Matrix4f reversed = new Matrix4f().perspective(1.2f, 1.5f, 100f, 0.05f, true);
        DepthConvention r = DepthConvention.detect(reversed, true);
        assertEquals(1f, 0f * r.depthScale() + r.depthOffset(), 0f);
    }

    @Test
    void theMergeShaderCompilesAndCarriesTheConstants() {
        try (ShadercValidator validator = new ShadercValidator()) {
            assertEquals(Optional.empty(), validator.validate(HandDepth.MERGE_FRAGMENT, Stage.FRAGMENT, "hand depth"));
        }
        assertTrue(HandDepth.MERGE_FRAGMENT.contains(String.valueOf(HandDepth.NEAR))
            && HandDepth.MERGE_FRAGMENT.contains(String.valueOf(HandDepth.RANGE)));
    }
}
