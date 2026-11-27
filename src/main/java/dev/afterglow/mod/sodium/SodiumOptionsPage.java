package dev.afterglow.mod.sodium;

import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.IrisCompat;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Sodium shows its own video settings in place of the game's, so the "Shader Packs..." button goes there as a
 * page of Afterglow's. Sodium calls this only when it is installed.
 */
public final class SodiumOptionsPage implements ConfigEntryPoint {
    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        // Iris adds its own page, and its screen keeps the same choice.
        if (IrisCompat.INSTALLED || AfterglowMod.packs() == null) {
            return;
        }
        builder.registerOwnModOptions()
            .setNonTintedIcon(Identifier.fromNamespaceAndPath("afterglow", "textures/gui/logo.png"))
            .addPage(builder.createExternalPage()
            .setName(Component.translatable("afterglow.button.shaderPacks"))
            .setScreenConsumer(parent -> Minecraft.getInstance().gui.setScreen(AfterglowMod.packs().packScreen(parent))));
    }
}
