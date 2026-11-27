package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.IrisCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A "Shader Packs..." button at the end of the video settings, where OptiFine and Iris put theirs. */
@Mixin(VideoSettingsScreen.class)
abstract class VideoSettingsScreenMixin extends OptionsSubScreen {
    private VideoSettingsScreenMixin(Screen lastScreen, Options options, Component title) {
        super(lastScreen, options, title);
    }

    @Inject(method = "addOptions", at = @At("TAIL"))
    private void afterglow$packButton(CallbackInfo ci) {
        // Iris adds its own button here, and its screen keeps the same choice.
        if (AfterglowMod.packs() == null || IrisCompat.INSTALLED) {
            return;
        }
        Screen self = this;
        list.addBig(Button.builder(Component.translatable("afterglow.button.shaderPacks"),
            button -> Minecraft.getInstance().gui.setScreen(AfterglowMod.packs().packScreen(self))).build());
    }
}
