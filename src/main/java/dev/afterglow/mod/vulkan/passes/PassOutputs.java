package dev.afterglow.mod.vulkan.passes;

/** The pack's images a pass writes its result into, by the image's name. They change when the screen's size does. */
public interface PassOutputs {
    /** The Vulkan image, or 0 when the pack has no such image now. */
    long image(String name);

    /** A view of the whole image, or 0. */
    long view(String name);

    /** Width and height, or null. */
    int[] size(String name);
}
