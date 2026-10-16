package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NativePassesTest {
    @Test
    void nothingAskedIsNone() {
        assertEquals(NativePasses.NONE, NativePasses.parse("sun=true\n", Map.of()));
    }

    @Test
    void readsTaauScaleAndSharpness() {
        NativePasses p = NativePasses.parse("""
            afterglow.pass.taau=true
            afterglow.pass.taau.scale=0.67
            afterglow.pass.taau.sharpness=0.5
            """, Map.of());
        assertTrue(p.taau());
        assertEquals(0.67, p.scale());
        assertEquals(0.5, p.sharpness());
        assertEquals(List.of(), p.warnings());
    }

    @Test
    void scaleMayNameAnOptionMacro() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=RENDER_SCALE\n",
            Map.of("RENDER_SCALE", "0.5"));
        assertEquals(0.5, p.scale());
    }

    @Test
    void scaleWithoutTaauIsIgnored() {
        assertEquals(1.0, NativePasses.parse("afterglow.pass.taau.scale=0.5\n", Map.of()).scale());
    }

    @Test
    void unknownScaleIsAWarningAndFullSize() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=0.3\n", Map.of());
        assertEquals(1.0, p.scale());
        assertEquals(1, p.warnings().size());
    }

    @Test
    void macroThatIsNotANumberIsAWarning() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=STYLE\n",
            Map.of("STYLE", "fancy"));
        assertEquals(1.0, p.scale());
        assertEquals(1, p.warnings().size());
    }

    @Test
    void sharpnessIsClamped() {
        assertEquals(1.0, NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.sharpness=3\n", Map.of()).sharpness());
    }
}
