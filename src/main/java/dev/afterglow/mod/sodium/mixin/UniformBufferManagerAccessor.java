package dev.afterglow.mod.sodium.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Sodium writes its uniforms once a frame; the shadow pass needs a second set, and the frame must keep its own. */
@Mixin(value = UniformBufferManager.class, remap = false)
public interface UniformBufferManagerAccessor {
    @Accessor("hasUpdatedThisFrame")
    boolean afterglow$updated();

    @Accessor("hasUpdatedThisFrame")
    void afterglow$setUpdated(boolean updated);

    @Accessor("uniformData")
    GpuBufferSlice afterglow$data();

    @Accessor("uniformData")
    void afterglow$setData(GpuBufferSlice data);
}
