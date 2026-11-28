package dev.afterglow.mod;

/** Optional frame-time log, for comparing the mod against vanilla. Enabled with -Dafterglow.frameTimes=true. */
final class FrameTimer {
    static final boolean ENABLED = Boolean.getBoolean("afterglow.frameTimes");
    private static final int WINDOW = Integer.getInteger("afterglow.frameTimesWindow", 2000);
    private long windowStart;
    private int frames;
    private String last;

    void frame(String pack, boolean enabled) {
        long now = System.nanoTime();
        if (frames == 0) {
            windowStart = now;
        }
        if (++frames > WINDOW) {
            AfterglowMod.LOGGER.info("Frame time: avg {} us over {} frames (pack={}, enabled={})",
                (now - windowStart) / 1000 / WINDOW, WINDOW, pack.isEmpty() ? "none" : pack, enabled);
            last = "frame " + (now - windowStart) / 1000 / WINDOW + " us avg over " + WINDOW + " frames";
            frames = 1;
            windowStart = now;
        }
    }

    /** The last averages logged (frame time; GPU time per pass on Vulkan), or null before the first. */
    String lastReport() {
        String gpu = dev.afterglow.mod.vulkan.GpuTimer.lastReport();
        if (last == null) {
            return gpu;
        }
        return gpu == null ? last : last + "; " + gpu;
    }
}
