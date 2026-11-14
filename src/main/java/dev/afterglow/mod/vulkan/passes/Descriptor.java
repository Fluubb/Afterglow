package dev.afterglow.mod.vulkan.passes;

/** What a pass binds under one of its binding names. Every image is in the general layout. */
public sealed interface Descriptor permits Descriptor.Sampled, Descriptor.Storage, Descriptor.Buffer {
    /** A texture read through a sampler. */
    record Sampled(long imageView, long sampler) implements Descriptor {}

    /** An image written, or read and written, texel by texel. */
    record Storage(long imageView) implements Descriptor {}

    /** A storage buffer, or the frame's uniform buffer. */
    record Buffer(long buffer, long size) implements Descriptor {}
}
