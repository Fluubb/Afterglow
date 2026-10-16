package dev.afterglow.core;

import java.util.function.IntBinaryOperator;

/**
 * Which sections can cast a shadow in sunlight: a section whose top is lower than the lowest lit surface of its own
 * chunk column and the eight around it, less MARGIN blocks, is in ground the sun cannot reach (packs also shut
 * sunlight off underground by sky light). The neighbours keep a cliff face beside lower ground. A column whose surface
 * is not known keeps everything around it.
 */
public final class SurfaceCull {
    public static final int MARGIN = 8;
    public static final int UNKNOWN = Integer.MIN_VALUE;

    private final int originX;
    private final int originZ;
    private final int size;
    /** Per column of the grid: the lowest surface over it and its eight neighbours, or UNKNOWN. */
    private final int[] floor;

    public SurfaceCull(int centreChunkX, int centreChunkZ, int reach, IntBinaryOperator lowestSurface) {
        originX = centreChunkX - reach;
        originZ = centreChunkZ - reach;
        size = 2 * reach + 1;
        int[] own = new int[(size + 2) * (size + 2)];
        for (int i = 0; i < size + 2; i++) {
            for (int j = 0; j < size + 2; j++) {
                own[i * (size + 2) + j] = lowestSurface.applyAsInt(originX - 1 + i, originZ - 1 + j);
            }
        }
        floor = new int[size * size];
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                int lowest = Integer.MAX_VALUE;
                for (int di = 0; di < 3 && lowest != UNKNOWN; di++) {
                    for (int dj = 0; dj < 3; dj++) {
                        int h = own[(i + di) * (size + 2) + (j + dj)];
                        if (h == UNKNOWN) {
                            lowest = UNKNOWN;
                            break;
                        }
                        lowest = Math.min(lowest, h);
                    }
                }
                floor[i * size + j] = lowest;
            }
        }
    }

    /**
     * A chunk's lowest lit surface over all 256 of its columns (surfaceAt takes local x and z), so a shaft or ravine
     * anywhere in it counts; UNKNOWN when a column is at or below minY (nothing there).
     */
    public static int chunkSurface(int minY, IntBinaryOperator surfaceAt) {
        int lowest = Integer.MAX_VALUE;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int h = surfaceAt.applyAsInt(x, z);
                if (h <= minY) {
                    return UNKNOWN;
                }
                lowest = Math.min(lowest, h);
            }
        }
        return lowest;
    }

    /**
     * The frame to record as a column's first sample, so that columns sampled together fall due over the next period
     * frames rather than all on one: frame less a share of the period taken from the column's key.
     */
    public static long firstStamp(long key, long frame, int period) {
        long h = key * 0x9E3779B97F4A7C15L;
        h ^= h >>> 32;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return frame - Math.floorMod(h, (long) period);
    }

    public boolean keep(int sectionX, int sectionY, int sectionZ) {
        int i = sectionX - originX;
        int j = sectionZ - originZ;
        if (i < 0 || j < 0 || i >= size || j >= size) {
            return true;
        }
        int lowest = floor[i * size + j];
        return lowest == UNKNOWN || (sectionY << 4) + 16 >= lowest - MARGIN;
    }
}
