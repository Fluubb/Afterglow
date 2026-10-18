package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.PackManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class EntityRendererMixin {
    /** A pack with a shadow map casts the entities' shadows itself: the game's round shadow under each is left out. */
    @Inject(method = "extractShadow", at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$packCastsShadows(EntityRenderState state, Minecraft minecraft, Level level, CallbackInfo ci) {
        PackManager packs = AfterglowMod.packs();
        if (packs != null && packs.hidesEntityShadows()) {
            // The state is reused from frame to frame: clear what an earlier frame left, as the game does first.
            state.shadowPieces.clear();
            state.shadowRadius = 0f;
            ci.cancel();
        }
    }
}
