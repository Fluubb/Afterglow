package dev.afterglow.mod;

import dev.afterglow.core.BlockVolume;
import dev.afterglow.core.NativePasses;
import dev.afterglow.mod.vulkan.BlockVolumeUpload;
import dev.afterglow.mod.vulkan.PackImages;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Fills a pack's block volume (NativePasses.BlockVolumeRequest) from the client level, not from any render pass, so it
 * holds caves and the Nether as well as what the sun sees. Each frame it follows the camera and writes the queued
 * sections nearest it first, for at most BUDGET_NANOS of the render thread (at least one section), then records their
 * upload. A block stops light where the game's own light stops at it (getLightDampening of 15: stone, but not glass,
 * leaves or water). On the render thread only; the level's change hooks run there too.
 */
public final class BlockVolumeFiller implements AutoCloseable {
    /** The spec's limit on filling: 0.3 ms of the render thread a frame. */
    static final long BUDGET_NANOS = 300_000L;
    /** Sections written in one frame at most, whatever the time: the upload's staging room. */
    public static final int MAX_SECTIONS = 64;
    private static final boolean STATS = Boolean.getBoolean("afterglow.blockVolumeStats");
    /**
     * -Dafterglow.blockVolumeRefill=SECONDS writes the whole window again that often: for timing a full refill, as a
     * teleport causes, once the game has warmed up. With -Dafterglow.blockVolumeStats=true.
     */
    private static final long REFILL_NANOS = (long) (Double.parseDouble(System.getProperty("afterglow.blockVolumeRefill", "0")) * 1e9);
    private long refilled = System.nanoTime();

    private static BlockVolumeFiller active;

    private final NativePasses.BlockVolumeRequest request;
    private final BlockVolume volume;
    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;
    private final BlockVolumeUpload upload;
    private final ByteBuffer cells = ByteBuffer.allocateDirect(MAX_SECTIONS * BlockVolumeUpload.SECTION_BYTES)
        .order(ByteOrder.nativeOrder());
    private final int[][] placed = new int[MAX_SECTIONS][];
    private final int[] stamps = new int[MAX_SECTIONS];
    private long images;
    /** What one section has taken to write lately, in nanoseconds: a section is not started that would overrun. */
    private long sectionNanos = 100_000L;
    private ClientLevel level;
    private long statsSince = System.nanoTime();
    private long slowest;
    private int written;
    private int frames;

    public BlockVolumeFiller(NativePasses.BlockVolumeRequest request, int[] size) {
        this.request = request;
        sizeX = size[0];
        sizeY = size[1];
        sizeZ = size[2];
        volume = new BlockVolume(sizeX, sizeY, sizeZ);
        upload = new BlockVolumeUpload();
        active = this;
    }

    /** A block was set in the client level. */
    public static void blockChanged(int x, int y, int z) {
        BlockVolumeFiller filler = active;
        if (filler != null) {
            filler.volume.sectionChanged(x >> 4, y >> 4, z >> 4);
        }
    }

    /** A chunk came in from the server: every section of its column is written again. */
    public static void chunkChanged(int chunkX, int chunkZ) {
        BlockVolumeFiller filler = active;
        if (filler != null && filler.level != null) {
            for (int sy = filler.level.getMinSectionY(); sy <= filler.level.getMaxSectionY(); sy++) {
                filler.volume.sectionChanged(chunkX, sy, chunkZ);
            }
        }
    }

    /** Writes this frame's share of the volume and records its upload, before the begin programs. */
    public void fill(PackImages packImages, ClientLevel now, double cameraX, double cameraY, double cameraZ) {
        long cellsImage = packImages.vkImage(request.cellsImage());
        long sectionsImage = packImages.vkImage(request.sectionsImage());
        if (cellsImage == 0 || sectionsImage == 0 || now == null) {
            return;
        }
        // New images, or another level: everything in the window is written again.
        if (cellsImage != images || now != level) {
            if (cellsImage == images) {
                // The images still hold the last level's stamps: a section at the same coordinates would pass.
                upload.forget(sectionsImage);
            }
            images = cellsImage;
            level = now;
            volume.reset();
        }
        if (REFILL_NANOS > 0 && System.nanoTime() - refilled > REFILL_NANOS) {
            refilled = System.nanoTime();
            volume.reset();
        }
        volume.moveTo((int) Math.floor(cameraX), (int) Math.floor(cameraY), (int) Math.floor(cameraZ));
        long start = System.nanoTime();
        int count = 0;
        // A section is started only with room for twice the usual: some are much fuller than the average.
        while (count < MAX_SECTIONS && (count == 0 || System.nanoTime() - start + 2 * sectionNanos < BUDGET_NANOS)) {
            List<int[]> next = volume.nextSections(1);
            if (next.isEmpty()) {
                break;
            }
            int[] s = next.get(0);
            long began = System.nanoTime();
            writeSection(s[0], s[1], s[2], count);
            // A slow average follows the sections as they come: mostly air, or full of blocks.
            sectionNanos = (sectionNanos * 3 + (System.nanoTime() - began)) / 4;
            placed[count] = BlockVolume.texelOf(s[0], s[1], s[2], sizeX, sizeY, sizeZ);
            stamps[count] = BlockVolume.stamp(s[0], s[1], s[2]);
            count++;
        }
        long spent = System.nanoTime() - start;
        if (count > 0) {
            upload.record(cells, placed, stamps, count, cellsImage, sectionsImage);
        }
        if (STATS) {
            stats(spent, count);
        }
    }

    /** One section's 4096 cells into the staging copy, x fastest, then y, then z, as the upload lays them out. */
    private void writeSection(int sx, int sy, int sz, int slot) {
        int base = slot * BlockVolumeUpload.SECTION_BYTES;
        LevelChunkSection section = null;
        if (sy >= level.getMinSectionY() && sy <= level.getMaxSectionY()) {
            LevelChunk chunk = level.getChunkSource().getChunk(sx, sz, ChunkStatus.FULL, false);
            if (chunk != null && !chunk.isEmpty()) {
                section = chunk.getSection(level.getSectionIndexFromSectionY(sy));
            }
        }
        if (section == null || section.hasOnlyAir()) {
            for (int i = 0; i < 4096; i++) {
                cells.putShort(base + i * 2, (short) 0);
            }
            return;
        }
        // Sections are mostly long runs of one block (stone, air, water): the last block's cell is kept.
        BlockState last = null;
        short cell = 0;
        int i = 0;
        for (int z = 0; z < 16; z++) {
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = section.getBlockState(x, y, z);
                    if (state != last) {
                        last = state;
                        cell = (short) (state.isAir() ? 0 : BlockVolume.cell(packId(state), state.getLightEmission(),
                            state.getLightDampening() >= 15, state.isSolid()));
                    }
                    cells.putShort(base + i * 2, cell);
                    i++;
                }
            }
        }
    }

    /** The block's material id as the pack's shaders see it: its block.properties id less 10000, 0 for none. */
    private static int packId(BlockState state) {
        int id = BlockIds.idFor(state);
        return id >= 10000 ? id - 10000 : 0;
    }

    private void stats(long spent, int count) {
        slowest = Math.max(slowest, spent);
        written += count;
        frames++;
        long now = System.nanoTime();
        if (now - statsSince > 2_000_000_000L) {
            AfterglowMod.LOGGER.info("Block volume: {} sections queued, {} written over {} frames, slowest fill {} us, "
                + "a section about {} us", volume.queued(), written, frames, slowest / 1000, sectionNanos / 1000);
            statsSince = now;
            slowest = 0;
            written = 0;
            frames = 0;
        }
    }

    @Override
    public void close() {
        if (active == this) {
            active = null;
        }
        upload.close();
    }
}
