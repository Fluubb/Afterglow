package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.GbufferPass;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.injection.Redirect;
import dev.afterglow.mod.PackManager;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    /**
     * A pack's translucent terrain program can only run in the main pass, which the game uses for translucent
     * terrain on its classic path. The player's setting is not changed. require = 0: if a game update moves the
     * method, water is drawn by the game.
     */
    @Inject(method = "useImprovedTransparency", at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$classicForPackWater(CallbackInfoReturnable<Boolean> cir) {
        PackManager packs = AfterglowMod.packs();
        if (packs != null && packs.forcesClassicTransparency()) {
            cir.setReturnValue(false);
        }
    }

    /**
     * The hand has a pass of its own after the level. require = 0: if a game update moves it, the game draws the
     * hand and no hand depth reaches the pack.
     */
    @Redirect(method = "renderItemInHand", require = 0, at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
    private RenderPass afterglow$openHandPass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                              Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        return GbufferPass.openHand(encoder, label, color, clear, depth, depthClear);
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"), require = 0)
    private void afterglow$handPassDone(CallbackInfo ci) {
        GbufferPass.close();
    }

    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void afterglow$endOfLevel(CallbackInfo ci) {
        AfterglowMod.packs().endOfLevel();
    }
}
