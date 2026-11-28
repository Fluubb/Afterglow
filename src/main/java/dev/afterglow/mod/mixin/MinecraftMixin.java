package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    /** The shader pack reloads whenever the game reloads its resources (F3+T, resource pack changes). */
    @Inject(method = "reloadResourcePacks()Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"))
    private void afterglow$resourcesReloading(CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (AfterglowMod.packs() != null) {
            AfterglowMod.packs().requestReload();
        }
    }

    /** Quitting normally: a pack that was still loading did not end the game (see CrashGuard). Optional. */
    @Inject(method = "stop()V", at = @At("HEAD"), require = 0)
    private void afterglow$stopping(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (AfterglowMod.packs() != null) {
            AfterglowMod.packs().quitting();
        }
    }
}
