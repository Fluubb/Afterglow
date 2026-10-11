package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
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

    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void afterglow$endOfLevel(CallbackInfo ci) {
        AfterglowMod.packs().endOfLevel();
    }
}
