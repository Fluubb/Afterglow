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

    private static java.util.List<String> names(PassManifest manifest) {
        return manifest.bindings().stream().map(PassManifest.Binding::name).toList();
    }

    @Test
    void bloomManifestsMatchWhatBloomPassBinds() throws Exception {
        for (String entry : new String[] {"downsample", "upsample"}) {
            PassManifest m = PassFrameTest.fixture("passes/bloom/" + entry + ".json");
            // Bloom reads nothing of the frame block, so the compiler leaves the block out: the host binds it
            // only where a manifest has it.
            assertEquals(java.util.List.of("source", "target"), names(m), entry);
            assertEquals(PassManifest.Kind.SAMPLED_TEXTURE, m.binding("source").orElseThrow().kind());
            assertEquals(PassManifest.Kind.STORAGE_IMAGE, m.binding("target").orElseThrow().kind());
            assertEquals(java.util.List.of(new PassManifest.SpecConstant(0, "LEVELS", 6)), m.constants(), entry);
            assertEquals(20, m.pushConstantSize(), entry);
            assertArrayEquals(new int[] {8, 8, 1}, m.workgroupSize(), entry);
            assertEquals(java.util.List.of(), m.capabilities(), entry);
        }
    }

    @Test
    void exposureVariantsDifferOnlyInCapabilities() throws Exception {
        PassManifest base = PassFrameTest.fixture("passes/exposure/histogram.json");
        PassManifest subgroup = PassFrameTest.fixture("passes/exposure/histogram.subgroup.json");
        assertSameShape(base, subgroup);
        assertEquals(java.util.List.of("frame", "source", "bins"), names(base));
        assertEquals(PassManifest.Kind.STORAGE_BUFFER, base.binding("bins").orElseThrow().kind());
        assertEquals(4, base.pushConstantSize());
        assertArrayEquals(new int[] {16, 16, 1}, base.workgroupSize());
        assertEquals(java.util.List.of(), base.capabilities());
        assertTrue(subgroup.capabilities().containsAll(
            java.util.List.of("GroupNonUniformArithmetic", "GroupNonUniformBallot")), subgroup.capabilities().toString());

        java.util.Map<String, PassManifest> variants = java.util.Map.of("", base, "subgroup", subgroup);
        assertEquals("subgroup", PassVariants.pick(variants, java.util.Set.of("GroupNonUniform",
            "GroupNonUniformArithmetic", "GroupNonUniformBallot")).orElseThrow().variant());
        assertEquals("", PassVariants.pick(variants, java.util.Set.of()).orElseThrow().variant());
    }

    /** The GLSL copy of the histogram (src/passfixtures/histogram.comp) binds exactly what the Slang one does. */
    @Test
    void glslHistogramMatchesSlang() throws Exception {
        PassManifest slang = PassFrameTest.fixture("passes/exposure/histogram.json");
        PassManifest glsl = PassFrameTest.fixture("histogram.comp.json");
        assertSameShape(slang, glsl);
        assertEquals(slang.capabilities(), glsl.capabilities());
    }

    @Test
    void resolveManifestMatchesWhatExposurePassBinds() throws Exception {
        PassManifest m = PassFrameTest.fixture("passes/exposure/resolve.json");
        assertEquals(java.util.List.of("frame", "bins", "exposure"), names(m));
        assertEquals(PassManifest.Kind.STORAGE_BUFFER, m.binding("bins").orElseThrow().kind());
        assertEquals(PassManifest.Kind.STORAGE_IMAGE, m.binding("exposure").orElseThrow().kind());
        assertEquals(java.util.List.of(new PassManifest.SpecConstant(0, "DIMENSION", 0)), m.constants());
        assertEquals(0, m.pushConstantSize());
        assertArrayEquals(new int[] {1, 1, 1}, m.workgroupSize());
    }

    @Test
    void everyShippedPassHasTheFrameBlockWhereItUsesIt() throws Exception {
        for (String path : new String[] {"passes/exposure/histogram.json", "passes/exposure/resolve.json"}) {
            PassManifest m = PassFrameTest.fixture(path);
            assertEquals(0, m.binding("frame").orElseThrow().binding(), path);
            for (PassManifest.Member member : m.frame()) {
                assertEquals(PassFrame.OFFSETS.get(member.name()), member.offset(), path + " " + member.name());
            }
        }
    }
}
