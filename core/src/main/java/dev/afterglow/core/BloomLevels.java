package dev.afterglow.core;

/** The sizes of the bloom pass's chain of ever smaller images. */
public final class BloomLevels {
    private BloomLevels() {}

    /**
     * Width and height of each level: level 0 is half the render rounded up, each next level half the one before
     * rounded up, never below one texel. Rounding up keeps every pixel of a level inside the level below it.
     */
    public static int[][] sizes(int renderWidth, int renderHeight, int levels) {
        int[][] sizes = new int[levels][2];
        int width = renderWidth;
        int height = renderHeight;
        for (int i = 0; i < levels; i++) {
            width = Math.max(1, (width + 1) / 2);
            height = Math.max(1, (height + 1) / 2);
            sizes[i][0] = width;
            sizes[i][1] = height;
        }
        return sizes;
    }
}
