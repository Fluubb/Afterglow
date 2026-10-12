package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.junit.jupiter.api.Test;

class ProgramSwitchesTest {
    static final Set<String> ON = Set.of("SHADOW", "FXAA", "LIGHT_SHAFT");

    @Test
    void literalsWorkWithNoOptions() {
        ProgramSwitches s = ProgramSwitches.parse("program.composite1.enabled=false\nprogram.composite2.enabled = true\n", Set.of());
        assertTrue(s.isDisabled("", "composite1"));
        assertFalse(s.isDisabled("", "composite2"));
        assertTrue(s.warnings().isEmpty());
    }

    @Test
    void anOptionNameIsTrueWhenTheOptionIsDefined() {
        ProgramSwitches s = ProgramSwitches.parse("""
            program.world0/shadow.enabled=SHADOW
            program.world0/composite2.enabled=MOTION_BLUR
            """, ON);
        assertFalse(s.isDisabled("world0", "shadow"));
        assertTrue(s.isDisabled("world0", "composite2"));
        assertFalse(s.isDisabled("", "composite2"));
        assertTrue(s.warnings().isEmpty(), s.warnings().toString());
    }

    @Test
    void andOrNotAndParentheses() {
        ProgramSwitches s = ProgramSwitches.parse("""
            program.a.enabled=FXAA && !RETRO_FILTER
            program.b.enabled=FXAA && !SHADOW
            program.c.enabled=MOTION_BLUR || LIGHT_SHAFT
            program.d.enabled=!(SHADOW || DOF) && FXAA
            program.e.enabled=(DOF || FXAA) && (SHADOW && !DOF)
            program.f.enabled=DOF || MOTION_BLUR && SHADOW
            """, ON);
        assertFalse(s.isDisabled("", "a"));
        assertTrue(s.isDisabled("", "b"));
        assertFalse(s.isDisabled("", "c"));
        assertTrue(s.isDisabled("", "d"));
        assertFalse(s.isDisabled("", "e"));
        assertTrue(s.isDisabled("", "f"));
        assertTrue(s.warnings().isEmpty(), s.warnings().toString());
    }

    @Test
    void whatCannotBeReadLeavesTheProgramEnabledWithAWarning() {
        ProgramSwitches s = ProgramSwitches.parse("""
            program.a.enabled=FXAA &&
            program.b.enabled=SHADOW > 2
            program.c.enabled=(DOF
            """, ON);
        assertFalse(s.isDisabled("", "a"));
        assertFalse(s.isDisabled("", "b"));
        assertFalse(s.isDisabled("", "c"));
        assertEquals(3, s.warnings().size());
        assertTrue(s.warnings().get(1).contains("shaders.properties:2"), s.warnings().get(1));
    }
}
