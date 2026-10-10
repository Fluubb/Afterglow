package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void afterglow$endOfLevel(CallbackInfo ci) {
        AfterglowMod.packs().endOfLevel();
    }
}
