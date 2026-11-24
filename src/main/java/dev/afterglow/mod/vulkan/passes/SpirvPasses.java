package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.VK10.*;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.afterglow.core.NativePasses.PassRequest;
import dev.afterglow.core.PackException;
import dev.afterglow.core.PassManifest;
import dev.afterglow.core.PassVariants;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkClearColorValue;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkImageSubresourceRange;
import org.lwjgl.vulkan.VkMemoryBarrier;
import org.lwjgl.vulkan.VkPipelineCacheCreateInfo;
import org.lwjgl.vulkan.VkSamplerCreateInfo;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;

/**
 * The native pass host: loads the passes the build made (SPIR-V and a manifest each, whatever language they were
 * written in), makes their pipelines for the device, and runs the passes a pack asked for, each writing one of the
 * pack's images. A pass that cannot be made or fails while running is turned off: its output is set to what the
 * pack reads as "off", and why is kept for the pack screen.
 */
public final class SpirvPasses implements AutoCloseable {
    /** Makes the pass of a request; its pipelines come from host. */
    public interface Factory {
        NativePass make(PassRequest request, SpirvPasses host, PassOutputs outputs) throws PackException;
    }

    /**
     * What outlives a pack reload on a device: its shader modules and its pipeline cache. A reload makes pipelines
     * again, never modules. Kept until the device goes, by the device's address.
     */
    private static final class Shared {
        final Map<String, Long> modules = new HashMap<>();
        long pipelineCache;
    }

    private static final Map<Long, Shared> SHARED = new ConcurrentHashMap<>();
    /** How many shader modules were made since the game started: a reload must not raise it. */
    private static int modulesMade;

    private final PassDevice device;
    private final PassAssets assets;
    private final Shared shared;
    private final Map<String, List<String>> index = new LinkedHashMap<>();
    private final List<NativePass> passes = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private final List<String> newFailures = new ArrayList<>();
    private final long linearSampler;

    private SpirvPasses(PassDevice device, PassAssets assets) throws PackException {
        this.device = device;
        this.assets = assets;
        this.shared = SHARED.computeIfAbsent(device.vk().address(), k -> new Shared());
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer out = stack.mallocLong(1);
            if (shared.pipelineCache == 0) {
                check(vkCreatePipelineCache(device.vk(), VkPipelineCacheCreateInfo.calloc(stack).sType$Default(), null,
                    out), "the passes' pipeline cache");
                shared.pipelineCache = out.get(0);
            }
            check(vkCreateSampler(device.vk(), VkSamplerCreateInfo.calloc(stack).sType$Default()
                .magFilter(VK_FILTER_LINEAR).minFilter(VK_FILTER_LINEAR).mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST)
                .addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                .addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).maxLod(0f), null, out), "the passes' sampler");
            linearSampler = out.get(0);
        }
        byte[] text;
        try {
            text = assets.read("index.json");
        } catch (IOException e) {
            throw new PackException("the native passes' index cannot be read: " + e.getMessage(), null, 0);
        }
        if (text == null) {
            throw new PackException("this build of Afterglow has no native passes in it", null, 0);
        }
        try {
            JsonObject root = JsonParser.parseString(new String(text, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                List<String> variants = new ArrayList<>();
                e.getValue().getAsJsonArray().forEach(v -> variants.add(v.getAsString()));
                index.put(e.getKey(), variants);
            }
        } catch (RuntimeException e) {
            throw new PackException("the native passes' index is not what the build writes: " + e.getMessage(), null, 0);
        }
    }

    /**
     * The host with a pass for each request the device can run. A request whose pass cannot be made is left out,
     * with its reason among failures(); its output image was cleared when the pack's images were made, which is
     * what the pack reads as "off". Throws only when no pass can ever work here (the build has none).
     */
    public static SpirvPasses create(PassDevice device, PassAssets assets, List<PassRequest> requests,
                                     PassOutputs outputs, Factory factory) throws PackException {
        SpirvPasses host = new SpirvPasses(device, assets);
        for (PassRequest request : requests) {
            try {
                host.passes.add(factory.make(request, host, outputs));
            } catch (PackException | RuntimeException e) {
                host.fail(request.name(), e);
            }
        }
        return host;
    }

    private void fail(String pass, Exception e) {
        String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        String failure = why.startsWith(pass + " is off") ? why : pass + " is off: " + why;
        failures.add(failure);
        newFailures.add(failure);
    }

    /** A sampler for a pass's own images: linear, clamped. */
    public long linearSampler() {
        return linearSampler;
    }

    public PassDevice device() {
        return device;
    }

    /**
     * The pipeline of an entry point, in the build that uses the most of what the device can do, with the constants
     * the request gave. Throws "<pass> is off: the device lacks ..." when the device can run no build of it.
     */
    public PassPipeline pipeline(String pass, String entry, Map<String, Integer> constants) throws PackException {
        return pipeline(pass, entry, constants, null);
    }

    /**
     * As above, but with a build asked for by name: when this build of Afterglow has it and the device can run it,
     * it is the one taken, whatever the others could use. For comparing builds of one entry point.
     */
    public PassPipeline pipeline(String pass, String entry, Map<String, Integer> constants, String wanted)
            throws PackException {
        String key = pass + "." + entry;
        List<String> variants = index.get(key);
        if (variants == null) {
            throw new PackException("this build of Afterglow has no pass " + key, null, 0);
        }
        Map<String, PassManifest> manifests = new HashMap<>();
        for (String variant : variants) {
            String path = path(pass, entry, variant) + ".json";
            byte[] json = read(path);
            try {
                manifests.put(variant, PassManifest.parse(new String(json, StandardCharsets.UTF_8)));
            } catch (PackException e) {
                throw new PackException(path + ": " + e.getMessage(), null, 0);
            }
        }
        PassVariants.Choice choice = null;
        if (wanted != null && manifests.containsKey(wanted)) {
            choice = PassVariants.pick(Map.of(wanted, manifests.get(wanted)), device.capabilities()).orElse(null);
        }
        if (choice == null) {
            choice = PassVariants.pick(manifests, device.capabilities()).orElse(null);
        }
        if (choice == null) {
            throw new PackException(pass + " is off: the device lacks "
                + String.join(", ", PassVariants.lacking(manifests, device.capabilities())), null, 0);
        }
        String label = key + (choice.variant().isEmpty() ? "" : " (" + choice.variant() + ")");
        return new PassPipeline(device, label, choice.variant(), choice.manifest(),
            module(path(pass, entry, choice.variant()) + ".spv"), shared.pipelineCache,
            PassVariants.constantValues(choice.manifest(), constants));
    }

    private static String path(String pass, String entry, String variant) {
        return pass + "/" + entry + (variant.isEmpty() ? "" : "." + variant);
    }

    private byte[] read(String path) throws PackException {
        try {
            byte[] bytes = assets.read(path);
            if (bytes == null) {
                throw new PackException("this build of Afterglow has no " + path, null, 0);
            }
            return bytes;
        } catch (IOException e) {
            throw new PackException(path + " cannot be read: " + e.getMessage(), null, 0);
        }
    }

    private long module(String path) throws PackException {
        Long made = shared.modules.get(path);
        if (made != null) {
            return made;
        }
        byte[] bytes = read(path);
        ByteBuffer code = MemoryUtil.memAlloc(bytes.length);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            code.put(bytes).flip();
            LongBuffer out = stack.mallocLong(1);
            check(vkCreateShaderModule(device.vk(), VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(code),
                null, out), path + "'s shader module");
            shared.modules.put(path, out.get(0));
            modulesMade++;
            return out.get(0);
        } finally {
            MemoryUtil.memFree(code);
        }
    }

    /** How many shader modules were made since the game started. A pack reload or a preset change leaves it alone. */
    public static int modulesMade() {
        return modulesMade;
    }

    /**
     * Destroys what is kept for a device across reloads. Only when the device itself is about to go. The mod never
     * calls it: the game destroys its Vulkan device only when it exits, so what is kept here lives as long as the
     * game, which is what a reload wants (no shader modules made again). The tests call it for their own devices.
     */
    public static void forget(PassDevice device) {
        Shared shared = SHARED.remove(device.vk().address());
        if (shared != null) {
            shared.modules.values().forEach(module -> vkDestroyShaderModule(device.vk(), module, null));
            if (shared.pipelineCache != 0) {
                vkDestroyPipelineCache(device.vk(), shared.pipelineCache, null);
            }
        }
    }

    /** Makes what the passes own for a render of this size. A pass that cannot is turned off. */
    public void allocate(VkCommandBuffer commands, int renderWidth, int renderHeight) {
        for (NativePass pass : new ArrayList<>(passes)) {
            try {
                pass.allocate(commands, renderWidth, renderHeight);
            } catch (PackException | RuntimeException e) {
                off(pass, commands, e);
            }
        }
        barrier(commands);
    }

    /** Records every pass, each timed as "native:<name>". A pass that throws is turned off for good. */
    public void dispatchAll(NativePass.Context context, NativePass.Timer timer) {
        dispatch(null, context, timer);
    }

    /** Whether any pass that runs at this stage is on. */
    public boolean hasStage(dev.afterglow.core.PassCatalog.Stage stage) {
        return passes.stream().anyMatch(pass -> pass.stage() == stage);
    }

    /** Records the passes of one stage (every pass when stage is null), as dispatchAll does. */
    public void dispatch(dev.afterglow.core.PassCatalog.Stage stage, NativePass.Context context,
                         NativePass.Timer timer) {
        for (NativePass pass : new ArrayList<>(passes)) {
            if (stage != null && pass.stage() != stage) {
                continue;
            }
            String label = "native:" + pass.name();
            timer.begin(label);
            try {
                pass.record(context);
            } catch (PackException | RuntimeException e) {
                off(pass, context.commands(), e);
            }
            timer.end(label);
        }
    }

    /**
     * Records the passes that run just before the pack program named program (stage BEFORE_PROGRAM), as dispatch
     * does: each timed as "native:<name>", and a pass that throws turned off for good.
     */
    public void dispatchBefore(String program, NativePass.Context context, NativePass.Timer timer) {
        for (NativePass pass : new ArrayList<>(passes)) {
            if (pass.stage() != dev.afterglow.core.PassCatalog.Stage.BEFORE_PROGRAM || !program.equals(pass.before())) {
                continue;
            }
            String label = "native:" + pass.name();
            timer.begin(label);
            try {
                pass.record(context);
            } catch (PackException | RuntimeException e) {
                off(pass, context.commands(), e);
            }
            timer.end(label);
        }
    }

    /** The pack programs the passes that run before one name, for checking against the pack's programs. */
    public java.util.Set<String> programsBefore() {
        java.util.Set<String> programs = new java.util.TreeSet<>();
        for (NativePass pass : passes) {
            if (pass.before() != null) {
                programs.add(pass.before());
            }
        }
        return programs;
    }

    /** Turns off every pass that runs before program, with why, as a pass that fails is. */
    public void offBefore(String program, VkCommandBuffer commands, String why) {
        for (NativePass pass : new ArrayList<>(passes)) {
            if (program.equals(pass.before())) {
                off(pass, commands, new PackException(pass.name() + " is off: " + why, null, 0));
            }
        }
    }

    private void off(NativePass pass, VkCommandBuffer commands, Exception e) {
        passes.remove(pass);
        fail(pass.name(), e);
        try {
            pass.neutral(commands);
        } catch (RuntimeException ignored) {
            // The output keeps what it had: the pass is off all the same.
        }
        pass.close();
    }

    /** The passes that run, by name. */
    public List<String> running() {
        return passes.stream().map(NativePass::name).toList();
    }

    /** Why each pass that is off is off. */
    public List<String> failures() {
        return List.copyOf(failures);
    }

    /** The failures since this was last called, for telling the player once. */
    public List<String> takeNewFailures() {
        List<String> taken = List.copyOf(newFailures);
        newFailures.clear();
        return taken;
    }

    @Override
    public void close() {
        passes.forEach(NativePass::close);
        passes.clear();
        long sampler = linearSampler;
        device.destroyLater().accept(() -> vkDestroySampler(device.vk(), sampler, null));
    }

    /** Every earlier write visible to every later command: after each dispatch, as the game does after a pass. */
    public static void barrier(VkCommandBuffer commands) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int all = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_READ_BIT
                | VK_ACCESS_TRANSFER_WRITE_BIT | VK_ACCESS_UNIFORM_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_READ_BIT
                | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
            vkCmdPipelineBarrier(commands, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0,
                VkMemoryBarrier.calloc(1, stack).sType$Default().srcAccessMask(all).dstAccessMask(all), null, null);
        }
    }

    /** Clears a whole image in the general layout to zero. */
    public static void clear(VkCommandBuffer commands, long image) {
        if (image == 0) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            vkCmdClearColorImage(commands, image, VK_IMAGE_LAYOUT_GENERAL, VkClearColorValue.calloc(stack),
                VkImageSubresourceRange.calloc(stack).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1));
        }
        barrier(commands);
    }

    private static void check(int result, String what) throws PackException {
        if (result != VK_SUCCESS) {
            throw new PackException(what + " could not be made (Vulkan error " + result + ")", null, 0);
        }
    }
}
