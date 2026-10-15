package dev.afterglow.mod.vulkan;

/** Added to the game's Vulkan pipelines: true for one whose shaders declare the pack's images in set 1. */
public interface PackSetUser {
    boolean afterglow$usesPackSet();

    void afterglow$setUsesPackSet(boolean value);
}
