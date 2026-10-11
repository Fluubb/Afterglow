package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.PackManager;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CloudRenderer.class)
abstract class CloudRendererMixin {
    /** A pack with clouds=off draws its own. Both of the game's cloud paths are left out while it is on. */
    @Inject(method = {"render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V", "renderOit"},
        at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$packHidesClouds(CallbackInfo ci) {
        PackManager packs = AfterglowMod.packs();
        if (packs != null && packs.hidesClouds()) {
            ci.cancel();
        }
    }
}
