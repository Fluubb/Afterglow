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
     * name (a uniform the pack has not got is absent). For a pass with a frame block of its own (CloudFrame): the
     * frame state, the pack's whole pool of custom uniforms (four floats a slot) and where each is by name; null, an
     * empty pool and no slots when the caller has none.
     */
    record Values(float cameraX, float cameraZ, float frameTime, Map<String, Float> uniforms,
                  dev.afterglow.core.FrameState state, float[] custom, Map<String, Integer> slots) {
        public static final Values NONE = new Values(0f, 0f, 0f, Map.of());

        public Values(float cameraX, float cameraZ, float frameTime, Map<String, Float> uniforms) {
            this(cameraX, cameraZ, frameTime, uniforms, null, new float[0], Map.of());
        }

        public float uniform(String name) {
            Float value = uniforms.get(name);
            return value == null ? 0f : value;
        }
    }

    /** The game's textures a pass reads, by the pack's sampler name (depthtex0, noisetex); null for one not there. */
    interface PassTextures {
        PassTextures NONE = name -> null;

        Descriptor.Sampled sampled(String name);
    }

    /**
     * What a frame gives a pass: the command buffer being recorded (outside any render pass), the picture so far
     * (colortex0, at the render's size; for a pass that runs after the shadow pass, last frame's), the frame
     * block's uniform buffer, the frame's values, and the game's textures it may read.
     */
    record Context(VkCommandBuffer commands, Descriptor.Sampled colour, long frameBuffer, int renderWidth,
                   int renderHeight, Values values, PassTextures textures) {
        public Context(VkCommandBuffer commands, Descriptor.Sampled colour, long frameBuffer, int renderWidth,
                       int renderHeight) {
            this(commands, colour, frameBuffer, renderWidth, renderHeight, Values.NONE);
        }

        public Context(VkCommandBuffer commands, Descriptor.Sampled colour, long frameBuffer, int renderWidth,
                       int renderHeight, Values values) {
            this(commands, colour, frameBuffer, renderWidth, renderHeight, values, PassTextures.NONE);
        }
    }

    String name();

    /** Where in the frame the pass runs. */
    default PassCatalog.Stage stage() {
        return PassCatalog.stage(name());
    }

    /** For a pass at the BEFORE_PROGRAM stage, the pack program it runs just before; null otherwise. */
    default String before() {
        return null;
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
