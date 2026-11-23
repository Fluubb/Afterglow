package dev.afterglow.mod.vulkan.passes;

import dev.afterglow.core.PackException;
import org.lwjgl.vulkan.VkCommandBuffer;

/** One of Afterglow's built-in compute passes (PassCatalog), as the host runs it each frame. */
public interface NativePass extends AutoCloseable {
    /** A timer for the pass's stretch of the frame; NONE times nothing. */
    interface Timer {
        Timer NONE = new Timer() {
            @Override
            public void begin(String label) {}

            @Override
            public void end(String label) {}
        };

        void begin(String label);

        void end(String label);
    }

    /**
     * What a frame gives a pass: the command buffer being recorded (outside any render pass), the picture so far
     * (colortex0, at the render's size), and the frame block's uniform buffer.
     */
    record Context(VkCommandBuffer commands, Descriptor.Sampled colour, long frameBuffer, int renderWidth,
                   int renderHeight) {}

    String name();

    /** Makes what the pass owns for a render of this size. Called again when the size changes. */
    void allocate(VkCommandBuffer commands, int renderWidth, int renderHeight) throws PackException;

    /** Records the pass. May throw: the host then turns the pass off. */
    void record(Context context) throws PackException;

    /** Sets the pass's output to what the pack reads as "off". */
    void neutral(VkCommandBuffer commands);

    @Override
    void close();
}
