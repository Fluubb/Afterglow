package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LiveOptionsTest {
    @Test
    void valuesInNameOrderWithDefaultsForUnset() {
        double[] values = LiveOptions.values(List.of("A", "B", "C"), Map.of("B", "2.5", "C", "false"),
            Map.of("A", "0.75", "B", "1.0", "C", "true"));
        assertArrayEquals(new double[] {0.75, 2.5, 0.0}, values);
    }

    @Test
    void wordsAreZeroAndTrueIsOne() {
        assertEquals(1.0, LiveOptions.number("true"));
        assertEquals(0.0, LiveOptions.number("purple"));
        assertEquals(-1.5, LiveOptions.number("-1.5"));
    }
}
