package dev.afterglow.mod;

import java.util.concurrent.atomic.AtomicLong;

/** Optional section-compile timing, for the meshing budget. Enabled with -Dafterglow.meshTimes=true. */
public final class MeshTimer {
    public static final boolean ENABLED = Boolean.getBoolean("afterglow.meshTimes");
    private static final AtomicLong NANOS = new AtomicLong();
    private static final AtomicLong SECTIONS = new AtomicLong();

    private MeshTimer() {}

    public static void add(long nanos) {
        NANOS.addAndGet(nanos);
        long count = SECTIONS.incrementAndGet();
        if (count % 100 == 0) {
            AfterglowMod.LOGGER.info("Meshing: {} sections, avg {} us per section", count, NANOS.get() / count / 1000);
        }
    }

    public static void reset() {
        NANOS.set(0);
        SECTIONS.set(0);
    }
}
