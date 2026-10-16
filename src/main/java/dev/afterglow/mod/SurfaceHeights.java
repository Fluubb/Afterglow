package dev.afterglow.mod;

import dev.afterglow.core.SurfaceCull;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Each chunk column's lowest lit surface: the lowest point of its world-surface heightmap over all 256 columns, stepped
 * down through water and other fluids to the first block that is not one (a lake bed is lit through its water). Kept
 * per chunk and sampled again every REFRESH_FRAMES frames, so digging or building is followed within a moment; chunks
 * sampled together fall due on different frames, so the work is spread out.
 */
public final class SurfaceHeights {
    public static final SurfaceHeights INSTANCE = new SurfaceHeights();
    public static final boolean OFF = Boolean.getBoolean("afterglow.noSurfaceCull");
    private static final int REFRESH_FRAMES = 40;
    private static final int MAX_FLUID_DEPTH = 64;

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
        sampledAt.put(key, last == Long.MIN_VALUE ? SurfaceCull.firstStamp(key, frame, REFRESH_FRAMES) : frame);
        return h;
    }

    private int sample(int chunkX, int chunkZ) {
        if (!level.hasChunk(chunkX, chunkZ)) {
            return SurfaceCull.UNKNOWN;
        }
        chunk = level.getChunk(chunkX, chunkZ);
        int minY = level.getMinY();
        int lowest = SurfaceCull.chunkSurface(minY, (x, z) -> surface(minY, x, z));
        chunk = null;
        return lowest;
    }

    private LevelChunk chunk;

    /**
     * One column's lit surface: the top of the world-surface heightmap, and on every fourth column each way, down
     * through fluid to the first block that is not one (where light lands on a lake bed). Fluid is walked only there to
     * keep the cost down over the sea: a bed is broad, and an unwalked column only counts its water's top, which is
     * never lower than the truth.
     */
    private int surface(int minY, int x, int z) {
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 1;
        if ((x & 3) != 2 || (z & 3) != 2 || y <= minY) {
            return y;
        }
        int worldX = chunk.getPos().getMinBlockX() + x;
        int worldZ = chunk.getPos().getMinBlockZ() + z;
        int floor = Math.max(minY, y - MAX_FLUID_DEPTH);
        int top = y - 1;
        while (top > floor && !chunk.getFluidState(pos.set(worldX, top, worldZ)).isEmpty()) {
            top--;
        }
        return top + 1;
    }
}
