package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** The manifests the build makes, checked in under src/test/resources/passfixtures by ./gradlew syncPassFixtures. */
class PassFixturesTest {
    /** Everything of a manifest but its entry point's name. */
    static void assertSameShape(PassManifest a, PassManifest b) {
        assertArrayEquals(a.workgroupSize(), b.workgroupSize());
        assertEquals(a.bindings(), b.bindings());
        assertEquals(a.constants(), b.constants());
        assertEquals(a.pushConstantSize(), b.pushConstantSize());
        assertEquals(a.frame(), b.frame());
    }

    @Test
    void bothLanguagesGiveTheSameManifest() throws Exception {
        PassManifest slang = PassFrameTest.fixture("fixture.slang.json");
        PassManifest glsl = PassFrameTest.fixture("fixture.comp.json");
        assertSameShape(slang, glsl);
        assertEquals(slang.capabilities(), glsl.capabilities());
        assertEquals(3, slang.bindings().size());
        assertEquals(12, slang.pushConstantSize());
    }
}
