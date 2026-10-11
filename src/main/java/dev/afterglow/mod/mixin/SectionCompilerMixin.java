package dev.afterglow.mod.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.afterglow.mod.BlockBitsHolder;
import dev.afterglow.mod.BlockIds;
import dev.afterglow.mod.MeshTimer;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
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

    @Unique
    private static final ThreadLocal<long[]> AFTERGLOW_START = ThreadLocal.withInitial(() -> new long[1]);

    @Inject(method = "compile", at = @At("HEAD"), require = 0)
    private void afterglow$begin(SectionPos pos, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, CallbackInfoReturnable<SectionCompiler.Results> cir) {
        AFTERGLOW_BITS.get()[0] = 0;
        if (MeshTimer.ENABLED) {
            AFTERGLOW_START.get()[0] = System.nanoTime();
        }
    }

    @Inject(method = "compile", at = @At("RETURN"), require = 0)
    private void afterglow$end(SectionPos pos, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, CallbackInfoReturnable<SectionCompiler.Results> cir) {
        if (MeshTimer.ENABLED) {
            MeshTimer.add(System.nanoTime() - AFTERGLOW_START.get()[0]);
        }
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

    /**
     * A block that holds a fluid without being one (seagrass, kelp, anything waterlogged) is meshed twice: its
     * fluid, then its model. The fluid's vertices carry the fluid's ID, as they do in OptiFine and Iris, so the
     * pack shades that water like any other.
     */
    @WrapOperation(method = "compile", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/block/FluidRenderer;tesselate(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/client/renderer/block/FluidRenderer$Output;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)V"))
    private void afterglow$fluidBlock(FluidRenderer renderer, BlockAndTintGetter level, BlockPos pos, FluidRenderer.Output output,
                                      BlockState state, FluidState fluid, Operation<Void> original) {
        if (!BlockIds.active()) {
            original.call(renderer, level, pos, output, state, fluid);
            return;
        }
        int[] bits = AFTERGLOW_BITS.get();
        int block = bits[0];
        bits[0] = BlockIds.bitsFor(fluid.createLegacyBlock());
        try {
            original.call(renderer, level, pos, output, state, fluid);
        } finally {
            bits[0] = block;
        }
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
