package dev.afterglow.mod;

import dev.afterglow.core.SurfaceCull;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Each chunk column's lowest lit surface: the world-surface heightmap at five points, stepped down through water and
 * other fluids to the first block that is not one (a lake bed is lit through its water). Kept per column and sampled
 * again at least every REFRESH_FRAMES frames, so digging or building is followed within a moment.
 */
public final class SurfaceHeights {
    public static final SurfaceHeights INSTANCE = new SurfaceHeights();
    public static final boolean OFF = Boolean.getBoolean("afterglow.noSurfaceCull");
    private static final int REFRESH_FRAMES = 40;
    private static final int MAX_FLUID_DEPTH = 64;
    private static final int[][] SAMPLES = {{2, 2}, {13, 2}, {2, 13}, {13, 13}, {8, 8}};

    private final Long2IntOpenHashMap heights = new Long2IntOpenHashMap();
    private final Long2LongOpenHashMap sampledAt = new Long2LongOpenHashMap();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private ClientLevel level;
    private long frame;

    private SurfaceHeights() {}

    /** The culling rule for this frame around a camera, or one that keeps everything when turned off. */
    public SurfaceCull cull(int centreChunkX, int centreChunkZ, int reach) {
        frame++;
        ClientLevel now = Minecraft.getInstance().level;
        if (now != level) {
            level = now;
            heights.clear();
            sampledAt.clear();
        }
        if (OFF || level == null) {
            return new SurfaceCull(centreChunkX, centreChunkZ, reach, (x, z) -> SurfaceCull.UNKNOWN);
        }
        return new SurfaceCull(centreChunkX, centreChunkZ, reach, this::lowest);
    }

    private int lowest(int chunkX, int chunkZ) {
        long key = ChunkPos.pack(chunkX, chunkZ);
        // A column is sampled again once REFRESH_FRAMES frames have passed since its last sample.
        long last = sampledAt.getOrDefault(key, Long.MIN_VALUE);
        if (last != Long.MIN_VALUE && frame - last < REFRESH_FRAMES) {
            return heights.get(key);
        }
        int h = sample(chunkX, chunkZ);
        heights.put(key, h);
        sampledAt.put(key, frame);
        return h;
    }

    private int sample(int chunkX, int chunkZ) {
        if (!level.hasChunk(chunkX, chunkZ)) {
            return SurfaceCull.UNKNOWN;
        }
        int lowest = Integer.MAX_VALUE;
        for (int[] s : SAMPLES) {
            int x = (chunkX << 4) + s[0];
            int z = (chunkZ << 4) + s[1];
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            if (y <= level.getMinY()) {
                return SurfaceCull.UNKNOWN;
            }
            // Down through fluid: the first block under the surface that is not a fluid is where light lands.
            int floor = Math.max(level.getMinY(), y - MAX_FLUID_DEPTH);
            int top = y - 1;
            while (top > floor && !level.getFluidState(pos.set(x, top, z)).isEmpty()) {
                top--;
            }
            lowest = Math.min(lowest, top + 1);
        }
        return lowest;
    }
}
