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
