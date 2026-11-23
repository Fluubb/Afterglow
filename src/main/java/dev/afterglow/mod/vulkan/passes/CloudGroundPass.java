package dev.afterglow.mod.vulkan.passes;

import dev.afterglow.core.NativePasses.PassRequest;
import dev.afterglow.core.PackException;
import dev.afterglow.core.PassCatalog;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;

/**
 * The ground under the built-in pack's Cumulus clouds (src/main/passes/cloudground), right after the shadow pass and
 * the pack's shadowcomp programs (its shadowcomp2 scatters the ground the shadow map sees): hold, then shape. Every
 * image is the pack's: ground and view are read (view is emptied), held is kept from frame to frame, the output is
 * what the clouds read.
 */
public final class CloudGroundPass implements NativePass {
    /** The pack's custom uniform the gap's reach comes from (Cloud Wrap). */
    static final String WRAP = "agCloudWrap";

    private final PassOutputs outputs;
    private final String output;
    private final String ground;
    private final String held;
    private final String view;
    private final PassPipeline hold;
    private final PassPipeline shape;

    public CloudGroundPass(PassRequest request, SpirvPasses host, PassOutputs outputs) throws PackException {
        this.outputs = outputs;
        this.output = request.outputImage();
        this.ground = request.inputs().get("ground");
        this.held = request.inputs().get("held");
        this.view = request.inputs().get("view");
        PassPipeline madeHold = host.pipeline(PassCatalog.CLOUD_GROUND, "hold", request.constants());
        try {
            shape = host.pipeline(PassCatalog.CLOUD_GROUND, "shape", request.constants());
        } catch (PackException | RuntimeException e) {
            madeHold.close();
            throw e;
        }
        hold = madeHold;
    }

    @Override
    public String name() {
        return PassCatalog.CLOUD_GROUND;
    }

    @Override
    public void allocate(VkCommandBuffer commands, int renderWidth, int renderHeight) {
        // Nothing here follows the render's size.
    }

    private long view(String name) throws PackException {
        long made = outputs.view(name);
        int[] size = outputs.size(name);
        if (made == 0 || size == null) {
            throw new PackException("the pack's image " + name + " is not there", null, 0);
        }
        if (size[0] != PassCatalog.CLOUD_GROUND_SIZE || size[1] != PassCatalog.CLOUD_GROUND_SIZE) {
            throw new PackException("the pack's image " + name + " is " + size[0] + "x" + size[1] + ", not "
                + PassCatalog.CLOUD_GROUND_SIZE + "x" + PassCatalog.CLOUD_GROUND_SIZE, null, 0);
        }
        return made;
    }

    /** The push constants both entry points take: camera x and z, frame time, Cloud Wrap. */
    static ByteBuffer push(MemoryStack stack, Values values) {
        ByteBuffer data = stack.malloc(16).order(ByteOrder.nativeOrder());
        data.putFloat(0, values.cameraX()).putFloat(4, values.cameraZ()).putFloat(8, values.frameTime())
            .putFloat(12, values.uniform(WRAP));
        return data;
    }

    @Override
    public void record(Context context) throws PackException {
        VkCommandBuffer commands = context.commands();
        Descriptor.Storage groundImage = new Descriptor.Storage(view(ground));
        Descriptor.Storage viewImage = new Descriptor.Storage(view(view));
        Descriptor.Storage heldImage = new Descriptor.Storage(view(held));
        Descriptor.Storage outputImage = new Descriptor.Storage(view(output));
        int size = PassCatalog.CLOUD_GROUND_SIZE;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer push = push(stack, context.values());
            hold.bind(commands, context.frameBuffer(), Map.of("ground", groundImage, "view", viewImage, "held", heldImage));
            hold.push(commands, push);
            hold.dispatch(commands, size, size);
            SpirvPasses.barrier(commands);
            shape.bind(commands, context.frameBuffer(), Map.of("held", heldImage, "smooth", outputImage));
            shape.push(commands, push);
            shape.dispatch(commands, size, size);
            SpirvPasses.barrier(commands);
        }
    }

    @Override
    public void neutral(VkCommandBuffer commands) {
        // As the images are made: the clouds read a ground of 0, far below them, and part round nothing.
        SpirvPasses.clear(commands, outputs.image(output));
    }

    @Override
    public void close() {
        hold.close();
        shape.close();
    }
}
