package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.afterglow.mod.BlockBitsHolder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Terrain vertices carry the current block's ID in the spare high bytes of their lightmap coordinate. */
@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMixin implements BlockBitsHolder {
    @Shadow @Final private boolean blockFormat;

    /** One int shared with the section compile that owns this builder; null for every other builder. */
    @Unique
    private int[] afterglow$holder;

    @Override
    public void afterglow$setHolder(int[] holder) {
        this.afterglow$holder = holder;
    }

    @Override
    public int[] afterglow$holder() {
        return afterglow$holder;
    }

    /** Block and model quads. */
    @ModifyVariable(method = "addVertex(FFFIFFIIFFF)V", at = @At("HEAD"), argsOnly = true, ordinal = 2, require = 0)
    private int afterglow$quadLight(int light) {
        int[] holder = afterglow$holder;
        return holder != null && blockFormat ? light | holder[0] : light;
    }

    /** Fluids. */
    @ModifyVariable(method = "setLight(I)Lcom/mojang/blaze3d/vertex/VertexConsumer;", at = @At("HEAD"), argsOnly = true,
        ordinal = 0, require = 0)
    private int afterglow$fluidLight(int light) {
        int[] holder = afterglow$holder;
        return holder != null && blockFormat ? light | holder[0] : light;
    }
}
