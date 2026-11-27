package dev.afterglow.mod.vulkan;

import static org.lwjgl.vulkan.VK10.*;

import dev.afterglow.mod.AfterglowMod;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkQueryPoolCreateInfo;

/**
 * Times a pack's passes on the GPU with timestamp queries, for -Dafterglow.frameTimes=true. Results are read four
 * frames late, never waited for, and logged as an average per label once per WINDOW frames. Marks go between
 * render passes only (the game's command buffer outside a pass).
 */
public final class GpuTimer implements AutoCloseable {
    private static final int FRAMES = 4;
    private static final int MARKS = 64;
    private static final int WINDOW = Integer.getInteger("afterglow.frameTimesWindow", 2000);

    private final VkDevice device;
    private final long pool;
    private final double nanosPerTick;
    private final List<List<String>> labels = new ArrayList<>();
    private final Map<String, double[]> totals = new LinkedHashMap<>();
    /** The last line logged, for the F3 screen; null before the first. */
    private static volatile String lastReport;
    private int frame = -1;
    private long frames;

    private GpuTimer(VkDevice device, long pool, double nanosPerTick) {
        this.device = device;
        this.pool = pool;
        this.nanosPerTick = nanosPerTick;
        for (int i = 0; i < FRAMES; i++) {
            labels.add(new ArrayList<>());
        }
    }

    /** A timer, or null unless frame times are asked for and the game runs on Vulkan with timestamps. */
    public static GpuTimer create() {
        if (!Boolean.getBoolean("afterglow.frameTimes") || VulkanExtras.device() == null) {
            return null;
        }
        VkDevice device = VulkanExtras.device().vkDevice();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.malloc(stack);
            vkGetPhysicalDeviceProperties(device.getPhysicalDevice(), properties);
            if (!properties.limits().timestampComputeAndGraphics()) {
                AfterglowMod.LOGGER.info("GPU pass times: the device cannot write timestamps");
                return null;
            }
            VkQueryPoolCreateInfo info = VkQueryPoolCreateInfo.calloc(stack)
                .sType$Default().queryType(VK_QUERY_TYPE_TIMESTAMP).queryCount(FRAMES * MARKS);
            LongBuffer out = stack.mallocLong(1);
            if (vkCreateQueryPool(device, info, null, out) != VK_SUCCESS) {
                return null;
            }
            return new GpuTimer(device, out.get(0), properties.limits().timestampPeriod());
        }
    }

    /** Before anything else of the pack this frame: reads the oldest frame's times and starts this one. */
    public void frameStart() {
        frame = (frame + 1) % FRAMES;
        if (frames++ >= FRAMES) {
            collect(frame);
        }
        labels.get(frame).clear();
        vkCmdResetQueryPool(VulkanExtras.commandBuffer(), pool, frame * MARKS, MARKS);
    }

    public void begin(String label) {
        mark(label + "<");
    }

    public void end(String label) {
        mark(label + ">");
    }

    private void mark(String label) {
        if (frame < 0 || labels.get(frame).size() == MARKS) {
            return;
        }
        List<String> now = labels.get(frame);
        vkCmdWriteTimestamp(VulkanExtras.commandBuffer(), VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, pool, frame * MARKS + now.size());
        now.add(label);
    }

    private void collect(int slot) {
        List<String> marks = labels.get(slot);
        if (!marks.isEmpty()) {
            long[] ticks = new long[marks.size()];
            if (vkGetQueryPoolResults(device, pool, slot * MARKS, marks.size(), ticks, 8, VK_QUERY_RESULT_64_BIT) == VK_SUCCESS) {
                Map<String, Long> open = new LinkedHashMap<>();
                // A label marked several times in a frame (mipmaps, copies) adds up; frames are counted once.
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (int i = 0; i < marks.size(); i++) {
                    String mark = marks.get(i);
                    String label = mark.substring(0, mark.length() - 1);
                    if (mark.endsWith("<")) {
                        open.put(label, ticks[i]);
                    } else if (open.containsKey(label)) {
                        double[] total = totals.computeIfAbsent(label, k -> new double[2]);
                        total[0] += (ticks[i] - open.remove(label)) * nanosPerTick;
                        if (seen.add(label)) {
                            total[1]++;
                        }
                    }
                }
            }
        }
        if (frames % WINDOW == 0 && !totals.isEmpty()) {
            StringBuilder line = new StringBuilder("GPU pass times (avg us):");
            totals.forEach((label, t) -> line.append(' ').append(label).append('=').append((long) (t[0] / t[1] / 1000)));
            AfterglowMod.LOGGER.info(line.toString());
            lastReport = line.toString();
            totals.clear();
        }
    }

    public static String lastReport() {
        return lastReport;
    }

    @Override
    public void close() {
        long p = pool;
        VkDevice d = device;
        VulkanExtras.destroyLater(() -> vkDestroyQueryPool(d, p, null));
    }
}
