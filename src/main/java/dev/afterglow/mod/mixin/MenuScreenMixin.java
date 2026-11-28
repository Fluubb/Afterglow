package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The menu key opens the shader pack screen over the title screen and the pause menu too. */
@Mixin(Screen.class)
abstract class MenuScreenMixin {
    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void afterglow$menuKey(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        Screen self = (Screen) (Object) this;
        if ((self instanceof TitleScreen || self instanceof PauseScreen) && AfterglowMod.packs() != null
                && AfterglowMod.packs().menuKeyPressed(self, event)) {
            cir.setReturnValue(true);
        }
    }
}
