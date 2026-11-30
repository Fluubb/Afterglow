package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IrisFeaturesTest {
    @Test
    void bothLists() {
        IrisFeatures f = IrisFeatures.parse("""
            iris.features.optional = CUSTOM_IMAGES SSBO  BLOCK_EMISSION_ATTRIBUTE
            iris.features.required=compute_shaders
            """);
        assertEquals(List.of("CUSTOM_IMAGES", "SSBO", "BLOCK_EMISSION_ATTRIBUTE"), f.optional());
        assertEquals(List.of("COMPUTE_SHADERS"), f.required());
    }

    @Test
    void missingRequiredFeatures() {
        IrisFeatures f = IrisFeatures.parse("iris.features.required = CUSTOM_IMAGES SSBO\n");
        assertEquals(List.of("SSBO"), f.missing(Set.of("IRIS_FEATURE_CUSTOM_IMAGES", "MC_VERSION")));
        assertEquals(List.of("CUSTOM_IMAGES", "SSBO"), f.missing(Set.of()));
        assertEquals(List.of(), IrisFeatures.parse("").missing(Set.of()));
    }

    @Test
    void featuresAfterglowHasEverywhereAreNeverMissing() {
        IrisFeatures f = IrisFeatures.parse("iris.features.required = ENTITY_TRANSLUCENT PER_BUFFER_BLENDING SSBO\n");
        assertEquals(List.of("SSBO"), f.missing(Set.of()));
    }

    @Test
    void whereImagesWorkAfterglowPresentsItselfAsIris() {
        assertEquals(java.util.Map.of("IRIS_FEATURE_CUSTOM_IMAGES", "", "IRIS_FEATURE_SSBO", "",
                "IRIS_FEATURE_COMPUTE_SHADERS", "", "IS_IRIS", "", "IRIS_VERSION", "11107"),
            IrisFeatures.macros(true));
        assertEquals(java.util.Map.of(), IrisFeatures.macros(false));
    }
}
