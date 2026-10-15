package dev.afterglow.core;

/**
 * The block a terrain quad belongs to, as at_midBlock tells packs: the quad's centre stepped 1/64 of a block
 * inward, against its normal, falls inside the block that made it, whether the face is a full block's, a slab's
 * or a plant's. The vertex shader does the same sum in GLSL (VertexLayout: afterglow_quadMidBlock); this copy is
 * for Sodium's vertex, which carries the cell.
 */
public final class MidBlock {
    private MidBlock() {}

    /** x, y and z hold the quad's four corners in drawing order. */
    public static int[] cell(float[] x, float[] y, float[] z) {
        // The normal from the diagonals, which no single collapsed corner can make zero.
        float ax = x[2] - x[0], ay = y[2] - y[0], az = z[2] - z[0];
        float bx = x[3] - x[1], by = y[3] - y[1], bz = z[3] - z[1];
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length > 0) {
            nx /= length;
            ny /= length;
            nz /= length;
        } else {
            nx = 0;
            ny = 1;
            nz = 0;
        }
        float cx = (x[0] + x[1] + x[2] + x[3]) * 0.25f - nx / 64f;
        float cy = (y[0] + y[1] + y[2] + y[3]) * 0.25f - ny / 64f;
        float cz = (z[0] + z[1] + z[2] + z[3]) * 0.25f - nz / 64f;
        return new int[] {(int) Math.floor(cx), (int) Math.floor(cy), (int) Math.floor(cz)};
    }

    /** A cell of a Sodium section (-8 to 23 each way) in fifteen bits: x, then y, then z, each plus 8 in five bits. */
    public static int packCell(int[] cell) {
        int packed = 0;
        for (int i = 0; i < 3; i++) {
            packed |= Math.max(0, Math.min(31, cell[i] + 8)) << (5 * i);
        }
        return packed;
    }
}
