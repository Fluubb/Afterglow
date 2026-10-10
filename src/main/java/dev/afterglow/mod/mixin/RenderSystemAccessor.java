package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RenderSystem.class)
public interface RenderSystemAccessor {
    @Accessor("currentPipelineCache")
    static PipelineCache afterglow$current() {
        throw new AssertionError();
    }

    @Accessor("fallbackPipelineCache")
    static PipelineCache afterglow$fallback() {
        throw new AssertionError();
    }
}
