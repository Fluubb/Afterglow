package dev.afterglow.mod;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.joml.Vector4fc;

/**
 * The level drawn into a colour texture of the pack's colortex0 format in place of the game's main target, which
 * is eight bits a channel. Between begin and end every render pass the game or the mod opens on the main target's
 * colour gets this texture instead, a clear of the main target's colour clears it, and binding it as a texture
 * binds this one. Pipelines drawn in such a pass are given copies for this format (see FormatVariants). The
 * composites read it, and final (or a plain copy) writes the main target after end.
 */
public final class LevelColor {
    private static GpuTexture mainTexture;
    private static GpuTexture levelTexture;
    private static GpuTextureView levelView;
    private static GpuFormat mainFormat;
    private static GpuFormat levelFormat;
    /** True while the open render pass draws into the level texture in place of the main target. */
    public static boolean passRedirected;

    private LevelColor() {}

    static void begin(GpuTexture main, GpuTexture level, GpuTextureView levelTextureView) {
        mainTexture = main;
        mainFormat = main.getFormat();
        levelTexture = level;
        levelView = levelTextureView;
        levelFormat = level.getFormat();
    }

    static void end() {
        mainTexture = null;
        levelTexture = null;
        levelView = null;
        passRedirected = false;
    }

    public static boolean active() {
        return mainTexture != null;
    }

    /** The format a pipeline drawn into the level texture must have, and the one it replaces. */
    public static GpuFormat levelFormat() {
        return levelFormat;
    }

    public static GpuFormat mainFormat() {
        return mainFormat;
    }

    /** The descriptor with the main target's colour replaced, or the same one when it has none. */
    public static RenderPassDescriptor redirect(RenderPassDescriptor descriptor) {
        passRedirected = false;
        if (mainTexture == null) {
            return descriptor;
        }
        List<RenderPassDescriptor.Attachment<Optional<Vector4fc>>> colors = descriptor.colorAttachments();
        List<RenderPassDescriptor.Attachment<Optional<Vector4fc>>> replaced = null;
        for (int i = 0; i < colors.size(); i++) {
            if (colors.get(i).textureView().texture() == mainTexture) {
                if (replaced == null) {
                    replaced = new ArrayList<>(colors);
                }
                replaced.set(i, new RenderPassDescriptor.Attachment<>(levelView, colors.get(i).clearValue()));
            }
        }
        if (replaced == null) {
            return descriptor;
        }
        passRedirected = true;
        return new RenderPassDescriptor(descriptor.label(), replaced, descriptor.depthAttachment(), descriptor.renderArea());
    }

    /** The texture to clear or copy in place of this one. */
    public static GpuTexture texture(GpuTexture texture) {
        return mainTexture != null && texture == mainTexture ? levelTexture : texture;
    }

    /** The view to bind in place of this one. */
    public static GpuTextureView view(GpuTextureView view) {
        return mainTexture != null && view != null && view.texture() == mainTexture ? levelView : view;
    }
}
