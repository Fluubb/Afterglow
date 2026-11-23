package dev.afterglow.mod.vulkan.passes;

import dev.afterglow.core.PackException;
import dev.afterglow.core.PassCatalog;
import java.util.Map;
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
     * Values of the frame a pass may need beside the frame block: the camera's world x and z as the pack's
     * cameraPosition has them, the frame time, and the first component of each of the pack's custom uniforms, by
     * name (a uniform the pack has not got is absent).
     */
    record Values(float cameraX, float cameraZ, float frameTime, Map<String, Float> uniforms) {
        public static final Values NONE = new Values(0f, 0f, 0f, Map.of());

        public float uniform(String name) {
            Float value = uniforms.get(name);
            return value == null ? 0f : value;
        }
    }

    /**
     * What a frame gives a pass: the command buffer being recorded (outside any render pass), the picture so far
     * (colortex0, at the render's size; for a pass that runs after the shadow pass, last frame's), the frame
     * block's uniform buffer, and the frame's values.
     */
    record Context(VkCommandBuffer commands, Descriptor.Sampled colour, long frameBuffer, int renderWidth,
                   int renderHeight, Values values) {
        public Context(VkCommandBuffer commands, Descriptor.Sampled colour, long frameBuffer, int renderWidth,
                       int renderHeight) {
            this(commands, colour, frameBuffer, renderWidth, renderHeight, Values.NONE);
        }
    }

    String name();

    /** Where in the frame the pass runs. */
    default PassCatalog.Stage stage() {
        return PassCatalog.stage(name());
    }

    /** Makes what the pass owns for a render of this size. Called again when the size changes. */
    void allocate(VkCommandBuffer commands, int renderWidth, int renderHeight) throws PackException;

    /** Records the pass. May throw: the host then turns the pass off. */
    void record(Context context) throws PackException;

    /** Sets the pass's output to what the pack reads as "off". */
    void neutral(VkCommandBuffer commands);

    @Override
    void close();
}
