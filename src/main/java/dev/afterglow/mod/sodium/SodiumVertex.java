package dev.afterglow.mod.sodium;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormatElement;
import dev.afterglow.core.MidBlock;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.BlockIds;
import dev.afterglow.mod.IrisCompat;
import dev.afterglow.mod.SodiumPipelines;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.system.MemoryUtil;

/**
 * Sodium's terrain vertex with what a shader pack reads added to the end of it: the quad's normal, its tangent,
 * the middle of its texture, and the pack's ID for its block with the cell of the block within its section beside it. Sodium's own part is written by Sodium's encoder
 * and read by Sodium's shader as before; the vertex grows from 20 bytes to 36.
 */
public final class SodiumVertex implements ChunkVertexType {
    private static final int ADDED = 16;
    /** The pack's ID of the block a meshing thread is working on. */
    private static final ThreadLocal<int[]> BLOCK = ThreadLocal.withInitial(() -> new int[1]);

    private static SodiumVertex wrapped;

    private final ChunkVertexType inner;
    private final VertexFormat format;
    private final int innerSize;

    private SodiumVertex(ChunkVertexType inner) {
        this.inner = inner;
        VertexFormat base = inner.getVertexFormat();
        this.innerSize = base.getVertexSize();
        VertexFormat.Builder builder = VertexFormat.builder(base.getStepRate());
        for (VertexFormatElement element : base.getElements()) {
            builder.addAttribute(element.name(), element.format());
        }
        this.format = builder.addAttribute("a_AfterglowNormal", GpuFormat.RGBA8_SNORM)
            .addAttribute("a_AfterglowTangent", GpuFormat.RGBA8_SNORM)
            .addAttribute("a_AfterglowMidTex", GpuFormat.RG16_UNORM)
            .addAttribute("a_AfterglowBlock", GpuFormat.RG16_UINT)
            .build();
        if (format.getVertexSize() != innerSize + ADDED) {
            throw new IllegalStateException("the extended vertex is " + format.getVertexSize() + " bytes, not " + (innerSize + ADDED));
        }
    }

    /**
     * The vertex type Sodium should mesh with. Its own when Iris is the one running packs, or when it cannot be
     * extended; the choice is made once, because Sodium keeps the pipelines it built for the first one.
     */
    public static synchronized ChunkVertexType wrap(ChunkVertexType current) {
        if (current instanceof SodiumVertex) {
            return current;
        }
        if (wrapped != null && wrapped.inner == current) {
            return wrapped;
        }
        if (IrisCompat.irisRunsPacks(FabricLoader.getInstance().getGameDir())) {
            return current;
        }
        try {
            wrapped = new SodiumVertex(current);
            SodiumPipelines.vertexTypeApplied = true;
            AfterglowMod.LOGGER.info("Sodium is installed: its terrain vertex is extended from {} to {} bytes for shader packs",
                wrapped.innerSize, wrapped.format.getVertexSize());
            return wrapped;
        } catch (RuntimeException | LinkageError e) {
            AfterglowMod.LOGGER.warn("Sodium's terrain vertex could not be extended; a pack's terrain programs are not used", e);
            return current;
        }
    }

    /** Called as Sodium starts on a block's model or its fluid. */
    public static void block(BlockState state) {
        BLOCK.get()[0] = BlockIds.active() ? BlockIds.idFor(state) : 0;
    }

    @Override
    public VertexFormat getVertexFormat() {
        return format;
    }

    @Override
    public ChunkVertexEncoder getEncoder() {
        ChunkVertexEncoder encoder = inner.getEncoder();
        int size = innerSize;
        int stride = size + ADDED;
        return (ptr, material, vertices, section) -> {
            // Sodium writes its four vertices packed together; they are then spread out, last first.
            encoder.write(ptr, material, vertices, section);
            for (int i = 3; i >= 1; i--) {
                long from = ptr + (long) i * size;
                long to = ptr + (long) i * stride;
                for (int offset = size - 4; offset >= 0; offset -= 4) {
                    MemoryUtil.memPutInt(to + offset, MemoryUtil.memGetInt(from + offset));
                }
            }
            ChunkVertexEncoder.Vertex a = vertices[0];
            ChunkVertexEncoder.Vertex b = vertices[1];
            ChunkVertexEncoder.Vertex c = vertices[2];
            ChunkVertexEncoder.Vertex d = vertices[3];
            // The normal from the diagonals, which no single collapsed corner can make zero.
            float nx = (c.y - a.y) * (d.z - b.z) - (c.z - a.z) * (d.y - b.y);
            float ny = (c.z - a.z) * (d.x - b.x) - (c.x - a.x) * (d.z - b.z);
            float nz = (c.x - a.x) * (d.y - b.y) - (c.y - a.y) * (d.x - b.x);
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
            int normal = pack(nx, ny, nz, 0);
            int tangent = tangent(a, b, c, nx, ny, nz);
            if (tangent == 0) {
                tangent = tangent(a, c, d, nx, ny, nz);
            }
            if (tangent == 0) {
                tangent = pack(1, 0, 0, 1);
            }
            int midU = unorm16((a.u + b.u + c.u + d.u) * 0.25f);
            int midV = unorm16((a.v + b.v + c.v + d.v) * 0.25f);
            int mid = midU | (midV << 16);
            int block = BLOCK.get()[0] & 0xFFFF;
            int cell = MidBlock.packCell(MidBlock.cell(new float[] {a.x, b.x, c.x, d.x},
                new float[] {a.y, b.y, c.y, d.y}, new float[] {a.z, b.z, c.z, d.z}));
            for (int i = 0; i < 4; i++) {
                long at = ptr + (long) i * stride + size;
                MemoryUtil.memPutInt(at, normal);
                MemoryUtil.memPutInt(at + 4, tangent);
                MemoryUtil.memPutInt(at + 8, mid);
                MemoryUtil.memPutInt(at + 12, block | (cell << 16));
            }
            return ptr + 4L * stride;
        };
    }

    /**
     * The tangent of the triangle p0 p1 p2: the direction the texture's u grows in, at right angles to the
     * normal, with the handedness OptiFine and Iris define. Zero when the triangle has no area or no texture area.
     */
    private static int tangent(ChunkVertexEncoder.Vertex p0, ChunkVertexEncoder.Vertex p1, ChunkVertexEncoder.Vertex p2,
                               float nx, float ny, float nz) {
        float e1x = p1.x - p0.x, e1y = p1.y - p0.y, e1z = p1.z - p0.z;
        float e2x = p2.x - p0.x, e2y = p2.y - p0.y, e2z = p2.z - p0.z;
        float d1u = p1.u - p0.u, d1v = p1.v - p0.v;
        float d2u = p2.u - p0.u, d2v = p2.v - p0.v;
        float det = d1u * d2v - d2u * d1v;
        if (det == 0) {
            return 0;
        }
        float tx = (e1x * d2v - e2x * d1v) / det;
        float ty = (e1y * d2v - e2y * d1v) / det;
        float tz = (e1z * d2v - e2z * d1v) / det;
        float bx = (e2x * d1u - e1x * d2u) / det;
        float by = (e2y * d1u - e1y * d2u) / det;
        float bz = (e2z * d1u - e1z * d2u) / det;
        float along = nx * tx + ny * ty + nz * tz;
        tx -= nx * along;
        ty -= ny * along;
        tz -= nz * along;
        float length = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
        if (!(length > 0)) {
            return 0;
        }
        tx /= length;
        ty /= length;
        tz /= length;
        // cross(tangent, normal) against the bitangent.
        float cx = ty * nz - tz * ny;
        float cy = tz * nx - tx * nz;
        float cz = tx * ny - ty * nx;
        return pack(tx, ty, tz, cx * bx + cy * by + cz * bz < 0 ? -1 : 1);
    }

    private static int pack(float x, float y, float z, float w) {
        return snorm8(x) | (snorm8(y) << 8) | (snorm8(z) << 16) | (snorm8(w) << 24);
    }

    private static int snorm8(float value) {
        return Math.round(Math.max(-1f, Math.min(1f, value)) * 127f) & 0xFF;
    }

    private static int unorm16(float value) {
        return Math.round(Math.max(0f, Math.min(1f, value)) * 65535f) & 0xFFFF;
    }
}
