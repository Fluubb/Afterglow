package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PassVariantsTest {
    private static PassManifest manifest(List<String> capabilities, List<PassManifest.SpecConstant> constants) {
        return new PassManifest("main", new int[] {16, 16, 1},
            List.of(new PassManifest.Binding(0, "frame", PassManifest.Kind.UNIFORM_BUFFER)), constants, 0,
            capabilities, List.of());
    }

    private static final PassManifest BASE = manifest(List.of(), List.of());
    private static final PassManifest SUBGROUP =
        manifest(List.of("GroupNonUniformArithmetic", "GroupNonUniformBallot"), List.of());

    @Test
    void picksSubgroupVariantWhenTheDeviceHasIt() {
        Optional<PassVariants.Choice> choice = PassVariants.pick(Map.of("", BASE, "subgroup", SUBGROUP),
            Set.of("GroupNonUniform", "GroupNonUniformArithmetic", "GroupNonUniformBallot"));
        assertEquals("subgroup", choice.orElseThrow().variant());
        assertSame(SUBGROUP, choice.orElseThrow().manifest());
    }

    @Test
    void fallsBackToBase() {
        Optional<PassVariants.Choice> choice = PassVariants.pick(Map.of("", BASE, "subgroup", SUBGROUP),
            Set.of("GroupNonUniformArithmetic"));
        assertEquals("", choice.orElseThrow().variant());
    }

    @Test
    void noVariantFits() {
        assertEquals(Optional.empty(),
            PassVariants.pick(Map.of("rayquery", manifest(List.of("RayQueryKHR"), List.of())), Set.of()));
    }

    @Test
    void tiesGoToTheFirstName() {
        PassManifest a = manifest(List.of("Float16"), List.of());
        PassManifest b = manifest(List.of("Int16"), List.of());
        assertEquals("a", PassVariants.pick(Map.of("b", b, "a", a), Set.of("Float16", "Int16")).orElseThrow().variant());
    }

    @Test
    void namesWhatTheDeviceLacks() {
        assertEquals(List.of("GroupNonUniformBallot"),
            PassVariants.lacking(Map.of("subgroup", SUBGROUP), Set.of("GroupNonUniformArithmetic")));
    }

    private static final PassManifest LEVELS =
        manifest(List.of(), List.of(new PassManifest.SpecConstant(0, "LEVELS", 6)));

    @Test
    void constantsFollowTheRequest() {
        assertArrayEquals(new int[] {4}, PassVariants.constantValues(LEVELS, Map.of("LEVELS", 4)));
        assertArrayEquals(new int[] {6}, PassVariants.constantValues(LEVELS, Map.of()));
        assertArrayEquals(new int[] {6}, PassVariants.constantValues(LEVELS, Map.of("DIMENSION", 2)),
            "a value the module has no constant for is not the module's concern");
    }

    @Test
    void constantsAreStableAcrossReloads() {
        assertArrayEquals(PassVariants.constantValues(LEVELS, Map.of("LEVELS", 4)),
            PassVariants.constantValues(LEVELS, Map.of("LEVELS", 4)));
        assertArrayEquals(new int[] {4}, PassVariants.constantValues(LEVELS, Map.of("LEVELS", 4)));
        assertArrayEquals(new int[] {6}, PassVariants.constantValues(LEVELS, Map.of("LEVELS", 6)));
        assertArrayEquals(new int[] {4}, PassVariants.constantValues(LEVELS, Map.of("LEVELS", 4)));
    }
}
