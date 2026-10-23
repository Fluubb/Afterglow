package dev.afterglow.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which sections of the level the block volume (NativePasses.BlockVolumeRequest) holds, and which still need writing.
 * The volume is a window of whole sections around the camera: n = size / 16 sections along each axis, centred on
 * the section boundary nearest the camera (windowStart), so the camera is never more than 8 blocks off its middle. A section lives at its coordinates modulo n (texelOf), so as the camera moves
 * only the sections entering the window are written, over the cells of the ones that left. A shader tells whether a
 * texel holds the section it wants by the stamp written beside it.
 *
 * <p>Cells, one per block, as the pack reads them (r16ui): bits 0-7 the pack's id for the block (0 for none or an id
 * above 255), bits 8-11 the light it gives (0-15), bit 12 set where it stops light, bit 13 where it stands solid
 * though light passes it (slabs, stairs, glass, ice, fences, leaves: water breaks against it).
 */
public final class BlockVolume {
    private final int sectionsX;
    private final int sectionsY;
    private final int sectionsZ;
    private final Set<Long> queue = new LinkedHashSet<>();
    /** The queue nearest first, made again only after it changed: taking one section at a time stays cheap. */
    private long[] order = new long[0];
    private int orderAt;
    private boolean ordered;
    private boolean placed;
    private int minX;
    private int minY;
    private int minZ;
    private int centreX;
    private int centreY;
    private int centreZ;

    /** sizeX, sizeY and sizeZ in cells, each a multiple of 16. */
    public BlockVolume(int sizeX, int sizeY, int sizeZ) {
        if (sizeX % 16 != 0 || sizeY % 16 != 0 || sizeZ % 16 != 0 || sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) {
            throw new IllegalArgumentException("a block volume is a whole number of sections each way");
        }
        sectionsX = sizeX / 16;
        sectionsY = sizeY / 16;
        sectionsZ = sizeZ / 16;
    }

    public static int cell(int packId, int emission, boolean opaque) {
        return cell(packId, emission, opaque, false);
    }

    public static int cell(int packId, int emission, boolean opaque, boolean solid) {
        int id = packId > 0 && packId <= 0xFF ? packId : 0;
        return id | (Math.max(0, Math.min(15, emission)) << 8) | (opaque ? 1 << 12 : 0)
            | (solid && !opaque ? 1 << 13 : 0);
    }

    /** What a section's texel of the sections image holds once the section is written there; never 0. */
    public static int stamp(int sx, int sy, int sz) {
        return (1 << 31) | (sx & 0x7FF) | ((sz & 0x7FF) << 11) | ((sy & 0x1FF) << 22);
    }

    /** The texel of the sections image a section lives at; its cells start at 16 times that. */
    public static int[] texelOf(int sx, int sy, int sz, int sizeX, int sizeY, int sizeZ) {
        return new int[] {Math.floorMod(sx, sizeX / 16), Math.floorMod(sy, sizeY / 16), Math.floorMod(sz, sizeZ / 16)};
    }

    /**
     * The first section of a window of the given number of sections along one axis, for a camera in the given block:
     * half the sections before the section boundary nearest it. blocklight.glsl's windowStart is the same, in cells.
     */
    public static int windowStart(int cameraBlock, int sections) {
        return ((cameraBlock + 8) >> 4) - sections / 2;
    }

    /** Follows the camera, given as the block it is in; the sections that come into the window are queued. */
    public void moveTo(int cameraBlockX, int cameraBlockY, int cameraBlockZ) {
        int cx = cameraBlockX >> 4;
        int cy = cameraBlockY >> 4;
        int cz = cameraBlockZ >> 4;
        int nx = windowStart(cameraBlockX, sectionsX);
        int ny = windowStart(cameraBlockY, sectionsY);
        int nz = windowStart(cameraBlockZ, sectionsZ);
        if (placed && nx == minX && ny == minY && nz == minZ) {
            return;
        }
        for (int x = nx; x < nx + sectionsX; x++) {
            for (int y = ny; y < ny + sectionsY; y++) {
                for (int z = nz; z < nz + sectionsZ; z++) {
                    if (!placed || !inside(x, y, z)) {
                        queue.add(pack(x, y, z));
                    }
                }
            }
        }
        placed = true;
        ordered = false;
        minX = nx;
        minY = ny;
        minZ = nz;
        centreX = cx;
        centreY = cy;
        centreZ = cz;
    }

    /** The images were made again and hold nothing: the next moveTo queues the whole window. */
    public void reset() {
        placed = false;
        ordered = false;
        queue.clear();
    }

    /** A block in this section changed, or the section came in from the server. */
    public void sectionChanged(int sx, int sy, int sz) {
        if (placed && inside(sx, sy, sz) && queue.add(pack(sx, sy, sz))) {
            ordered = false;
        }
    }

    /** The section's chunk was dropped: it is written again, as empty, since the level no longer has it. */
    public void sectionUnloaded(int sx, int sy, int sz) {
        sectionChanged(sx, sy, sz);
    }

    /** Up to max queued sections still in the window, nearest the camera first, taken off the queue. */
    public List<int[]> nextSections(int max) {
        if (!ordered) {
            queue.removeIf(key -> !inside(unpackX(key), unpackY(key), unpackZ(key)));
            order = queue.stream().sorted(Comparator.comparingInt(
                key -> distance(unpackX(key), unpackY(key), unpackZ(key)))).mapToLong(Long::longValue).toArray();
            orderAt = 0;
            ordered = true;
        }
        List<int[]> taken = new ArrayList<>();
        while (taken.size() < max && orderAt < order.length) {
            long key = order[orderAt++];
            if (queue.remove(key)) {
                taken.add(new int[] {unpackX(key), unpackY(key), unpackZ(key)});
            }
        }
        return taken;
    }

    public int queued() {
        queue.removeIf(key -> !inside(unpackX(key), unpackY(key), unpackZ(key)));
        return queue.size();
    }

    private boolean inside(int x, int y, int z) {
        return x >= minX && x < minX + sectionsX && y >= minY && y < minY + sectionsY && z >= minZ && z < minZ + sectionsZ;
    }

    private int distance(int x, int y, int z) {
        int dx = x - centreX;
        int dy = y - centreY;
        int dz = z - centreZ;
        return dx * dx + dy * dy + dz * dz;
    }

    // Section coordinates in 21 bits each, as the game's own section keys allow.
    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
    }

    private static int unpackX(long key) {
        return (int) (key << 1 >> 43);
    }

    private static int unpackY(long key) {
        return (int) (key << 22 >> 43);
    }

    private static int unpackZ(long key) {
        return (int) (key << 43 >> 43);
    }
}
