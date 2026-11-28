package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * When Iris has stood aside for Vulkan, its shader pack entries (its page in Sodium's settings, its key) open
 * Afterglow's shader pack screen: Afterglow runs the packs then, and Iris would only offer to switch to OpenGL.
 */
@Mixin(Gui.class)
abstract class IrisScreenMixin {
    private static final String IRIS_PLACEHOLDER = "net.irisshaders.iris.compat.sodium.config.ShaderPackScreenPlaceholder";
    private static final String IRIS_PACK_SCREEN = "net.irisshaders.iris.gui.screen.ShaderPackScreen";

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void afterglow$replaceIrisScreen(Screen screen, CallbackInfo ci) {
        if (screen == null || AfterglowMod.packs() == null || !AfterglowMod.packs().replacesIris()) {
            return;
        }
        String name = screen.getClass().getName();
        if (name.equals(IRIS_PLACEHOLDER) || name.equals(IRIS_PACK_SCREEN)) {
            ci.cancel();
            Gui gui = (Gui) (Object) this;
            if (AfterglowMod.packs().isPackScreen(gui.screen())) {
                // Already open (the one key pressed on a menu screen opened it): never a second over it.
                return;
            }
            // The screen it is opened over is where Iris's screen would have gone back to.
            gui.setScreen(AfterglowMod.packs().packScreen(gui.screen()));
        }
    }
}
