package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.PackManager;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
    /** A pack with sun=false draws its own sun, or none. require = 0: if a game update moves the method, the game's sun stays. */
    @Inject(method = "renderSun", at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$packHidesSun(CallbackInfo ci) {
        PackManager packs = AfterglowMod.packs();
        if (packs != null && packs.hidesSun()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderMoon", at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$packHidesMoon(CallbackInfo ci) {
        PackManager packs = AfterglowMod.packs();
        if (packs != null && packs.hidesMoon()) {
            ci.cancel();
        }
    }
}
