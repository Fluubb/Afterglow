package dev.afterglow.mod.vulkan.passes;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.afterglow.core.PackException;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The native cloudmarch pass (src/main/passes/cloudmarch) against the built-in pack's deferred1_a.csh and
 * deferred1_b.csh that it replaced (src/passfixtures/cloudmarch), run on the same Vulkan device over the same input,
 * frame after frame. Skipped without a Vulkan device, unless -PrequireVulkan.
 */
class CloudMarchDeviceTest {
    static VulkanHarness vulkan;

    @BeforeAll
    static void open() {
        vulkan = VulkanHarness.open();
        if (Boolean.getBoolean("afterglow.requireVulkan")) {
            assertNotNull(vulkan, "-PrequireVulkan is set but this machine has no Vulkan device with push descriptors");
        }
        assumeTrue(vulkan != null, "this machine has no Vulkan device with push descriptors");
    }

    @AfterAll
    static void close() {
        if (vulkan != null) {
            vulkan.close();
            vulkan = null;
        }
    }

    @AfterEach
    void noValidationErrors() {
        if (vulkan != null) {
            List<String> errors = List.copyOf(vulkan.validationErrors);
            vulkan.validationErrors.clear();
            assertEquals(List.of(), errors);
        }
    }

    @Test
    void theReferenceRunsCleanly() throws Exception {
        CloudCases.Case noon = CloudCases.find("half-medium-noon");
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, noon)) {
            run.frames(2, CloudCases.Path.STILL);
            float[] raw = run.rgba("cloud_raw_img");
            float[] rawd = run.red("cloud_rawd_img");
            boolean cloud = false;
            boolean clear = false;
            for (int i = 0; i < rawd.length; i++) {
                cloud |= raw[i * 4 + 3] > 0.05f;
                clear |= rawd[i] == 1e6f && raw[i * 4 + 3] == 0f;
            }
            assertTrue(cloud, "some texel shows cloud");
            assertTrue(clear, "some texel of sky shows none");
            int[] near = run.nearBlockTexel();
            assertEquals(-1f, rawd[near[1] * run.lowWidth() + near[0]], "the near land covers its block");
        }
    }
}
