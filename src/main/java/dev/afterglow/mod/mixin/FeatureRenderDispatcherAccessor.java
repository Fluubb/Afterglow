package dev.afterglow.mod.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What a second dispatcher for the shadow pass is built from, and the vertex buffer it is given of its own. */
@Mixin(FeatureRenderDispatcher.class)
public interface FeatureRenderDispatcherAccessor {
    @Accessor("modelManager")
    ModelManager afterglow$modelManager();

    @Accessor("atlasManager")
    AtlasManager afterglow$atlasManager();

    @Accessor("font")
    Font afterglow$font();

    @Accessor("gameRenderState")
    GameRenderState afterglow$gameRenderState();

    @Mutable
    @Accessor("stagedVertexBuffer")
    void afterglow$setStagedVertexBuffer(StagedVertexBuffer buffer);
}
