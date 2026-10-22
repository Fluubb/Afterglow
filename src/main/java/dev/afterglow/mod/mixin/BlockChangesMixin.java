package dev.afterglow.mod.mixin;

import dev.afterglow.mod.BlockVolumeFiller;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells the block volume (BlockVolumeFiller) when the client level's blocks change: a block set by the server or by
 * the player, and a chunk arriving. These are the level's own methods, below the renderer, so they fire with Sodium
 * as without it. require = 0: if a game update moves them, the volume keeps what it had until the camera moves on.
 */
@Mixin(ClientLevel.class)
abstract class BlockChangesMixin {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"), require = 0)
    private void afterglow$blockChanged(BlockPos pos, BlockState old, BlockState now, int flags, CallbackInfo ci) {
        BlockVolumeFiller.blockChanged(pos.getX(), pos.getY(), pos.getZ());
    }

    @Inject(method = "onChunkLoaded", at = @At("RETURN"), require = 0)
    private void afterglow$chunkLoaded(ChunkPos pos, CallbackInfo ci) {
        BlockVolumeFiller.chunkChanged(pos.x(), pos.z());
    }
}
