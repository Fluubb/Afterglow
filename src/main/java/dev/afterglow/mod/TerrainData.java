package dev.afterglow.mod;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;

/** Which of the always-on terrain hooks took effect, and what the mod may therefore do. */
public final class TerrainData {
    public static volatile boolean texelUsageApplied;
    public static volatile boolean alignmentApplied;
    public static volatile boolean lightmapMaskApplied;
    /** Set the first time the render pass hook that binds the texel buffer runs; it runs for every vertex buffer. */
    public static boolean vertexBufferHookSeen;
    private static volatile boolean quadFetchDisabled;
    private static final Set<String> LOGGED = new HashSet<>();

    private TerrainData() {}

    /** True when a terrain vertex shader may read its quad's corners from the vertex buffer. */
    public static boolean quadFetchAvailable() {
        if (Boolean.getBoolean("afterglow.noQuadFetch")) {
            logOnce("Terrain normals, tangents and mid-texture coordinates are off: -Dafterglow.noQuadFetch=true");
            return false;
        }
        if (quadFetchDisabled) {
            return false;
        }
        if (!vertexBufferHookSeen) {
            logOnce("Terrain normals, tangents and mid-texture coordinates are off: the vertex buffer hook did not apply");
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

    /** The quad fetch failed while drawing: stop using it for the rest of the session and rebuild the pack's variants. */
    public static void disableQuadFetch(String reason) {
        quadFetchDisabled = true;
        logOnce("Terrain normals, tangents and mid-texture coordinates are off: " + reason);
        if (AfterglowMod.packs() != null) {
            AfterglowMod.packs().requestReload();
        }
    }

    public static synchronized void logOnce(String message) {
        if (LOGGED.add(message)) {
            AfterglowMod.LOGGER.warn(message);
        }
    }
}
