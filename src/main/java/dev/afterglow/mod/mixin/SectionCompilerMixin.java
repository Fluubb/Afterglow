package dev.afterglow.mod.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.afterglow.mod.BlockBitsHolder;
import dev.afterglow.mod.BlockIds;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * While a section is meshed, the ID bits of the block being meshed are kept in one int per meshing thread.
 * Each layer's builder is handed that int once, so writing a vertex costs an array read and an OR.
 */
@Mixin(SectionCompiler.class)
abstract class SectionCompilerMixin {
    @Unique
    private static final ThreadLocal<int[]> AFTERGLOW_BITS = ThreadLocal.withInitial(() -> new int[1]);

    @Inject(method = "compile", at = @At("HEAD"), require = 0)
    private void afterglow$begin(CallbackInfoReturnable<?> cir) {
        AFTERGLOW_BITS.get()[0] = 0;
    }

    /** Once per block. */
    @ModifyExpressionValue(method = "compile", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState afterglow$currentBlock(BlockState state) {
        if (BlockIds.active()) {
            AFTERGLOW_BITS.get()[0] = BlockIds.bitsFor(state);
        }
        return state;
    }

    /** Once per layer per section: after that the builder already has its holder. */
    @Inject(method = "getOrBeginLayer", at = @At("RETURN"), require = 0)
    private void afterglow$attach(CallbackInfoReturnable<BufferBuilder> cir) {
        BlockBitsHolder builder = (BlockBitsHolder) cir.getReturnValue();
        if (builder.afterglow$holder() == null) {
            builder.afterglow$setHolder(AFTERGLOW_BITS.get());
        }
    }
}
