package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.VK11.*;

import java.util.Set;
import java.util.TreeSet;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkPhysicalDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties2;
import org.lwjgl.vulkan.VkPhysicalDeviceSubgroupProperties;

/**
 * The optional SPIR-V capabilities a device can run in compute shaders, by the names a pass manifest uses. Subgroup
 * operations are a property of the device, not a feature to switch on.
 */
public final class DeviceCaps {
    private DeviceCaps() {}

    /** -Dafterglow.noSubgroups=true: as a device without subgroup operations, so every pass runs its base build. */
    static final boolean NO_SUBGROUPS = Boolean.getBoolean("afterglow.noSubgroups");

    public static Set<String> read(VkPhysicalDevice physical) {
        Set<String> caps = new TreeSet<>();
        if (NO_SUBGROUPS) {
            return caps;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDeviceSubgroupProperties subgroup = VkPhysicalDeviceSubgroupProperties.calloc(stack).sType$Default();
            VkPhysicalDeviceProperties2 properties = VkPhysicalDeviceProperties2.calloc(stack).sType$Default()
                .pNext(subgroup.address());
            vkGetPhysicalDeviceProperties2(physical, properties);
            if ((subgroup.supportedStages() & VK_SHADER_STAGE_COMPUTE_BIT) == 0) {
                return caps;
            }
            int operations = subgroup.supportedOperations();
            add(caps, operations, VK_SUBGROUP_FEATURE_BASIC_BIT, "GroupNonUniform");
            add(caps, operations, VK_SUBGROUP_FEATURE_VOTE_BIT, "GroupNonUniformVote");
            add(caps, operations, VK_SUBGROUP_FEATURE_ARITHMETIC_BIT, "GroupNonUniformArithmetic");
            add(caps, operations, VK_SUBGROUP_FEATURE_BALLOT_BIT, "GroupNonUniformBallot");
            add(caps, operations, VK_SUBGROUP_FEATURE_SHUFFLE_BIT, "GroupNonUniformShuffle");
        }
        return caps;
    }

    private static void add(Set<String> caps, int operations, int bit, String name) {
        if ((operations & bit) != 0) {
            caps.add(name);
        }
    }
}
