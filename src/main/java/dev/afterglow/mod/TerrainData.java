package dev.afterglow.mod;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;

/** Which of the always-on terrain hooks took effect, and what the mod may therefore do. */
public final class TerrainData {
    public static volatile boolean texelUsageApplied;
    public static volatile boolean alignmentApplied;
    public static volatile boolean lightmapMaskApplied;
    private static final Set<String> LOGGED = new HashSet<>();

    private TerrainData() {}

    /** True when a terrain vertex shader may read its quad's corners from the vertex buffer. */
    public static boolean quadFetchAvailable() {
        if (Boolean.getBoolean("afterglow.noQuadFetch")) {
            logOnce("Terrain normals, tangents and mid-texture coordinates are off: -Dafterglow.noQuadFetch=true");
            return false;
        }
        if (!texelUsageApplied || !alignmentApplied) {
            logOnce("Terrain normals, tangents and mid-texture coordinates are off: the terrain buffer hooks did not apply");
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.levelRenderer == null || !mc.levelRenderer.isChunkRenderingUsingMultiDrawIndirect()) {
            logOnce("Terrain normals, tangents and mid-texture coordinates are off: the game is not using multi-draw indirect");
            return false;
        }
        return true;
    }

    /** True when block IDs may be written into the spare lightmap bits. */
    public static boolean blockIdsAvailable() {
        if (!lightmapMaskApplied) {
            logOnce("Block IDs (mc_Entity) are off: vanilla's lightmap lookup could not be masked");
            return false;
        }
        return true;
    }

    public static synchronized void logOnce(String message) {
        if (LOGGED.add(message)) {
            AfterglowMod.LOGGER.warn(message);
        }
    }
}
