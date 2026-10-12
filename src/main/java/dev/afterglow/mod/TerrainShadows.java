package dev.afterglow.mod;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import org.joml.Matrix4fc;

/** Another renderer's terrain, drawn into the shadow map in place of the game's own. */
public interface TerrainShadows {
    /**
     * Gets ready to draw the terrain within reach of the camera with the light's matrices. False when there is
     * nothing to draw with; end() must be called after a true.
     */
    boolean begin(double cameraX, double cameraY, double cameraZ, Matrix4fc modelView, Matrix4fc projection, int reachInSections);

    /** Draws the opaque terrain, or the translucent, into an open pass. */
    void draw(RenderPass pass, boolean translucent, GpuSampler atlasSampler);

    /** Puts back whatever begin() changed. */
    void end();
}
