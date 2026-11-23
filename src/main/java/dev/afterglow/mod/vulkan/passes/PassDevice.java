package dev.afterglow.mod.vulkan.passes;

import java.util.Set;
import java.util.function.Consumer;
import org.lwjgl.vulkan.VkDevice;

/**
 * What the native pass host needs of a Vulkan device: the device, its allocator, a way to destroy an object once
 * the frames that may still use it are done, and the optional SPIR-V capabilities it has (see DeviceCaps). The mod
 * gives the game's device; the tests a bare one.
 */
public record PassDevice(VkDevice vk, long vma, Consumer<Runnable> destroyLater, Set<String> capabilities) {}
