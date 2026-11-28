package dev.afterglow.mod.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.afterglow.mod.AfterglowMod;
import net.minecraft.client.gui.screens.Screen;

/**
 * Mod Menu's "Configure" button for Afterglow: the shader pack screen. While Iris runs packs (OpenGL) it is Iris's
 * shader pack screen, as Iris's own keys and button open. Only loaded when Mod Menu is installed.
 */
public final class ModMenuEntry implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            if (AfterglowMod.packs() == null) {
                return null;
            }
            if (AfterglowMod.packs().irisRunsPacks()) {
                return irisScreen(parent);
            }
            return AfterglowMod.packs().packScreen(parent);
        };
    }

    private static Screen irisScreen(Screen parent) {
        try {
            return (Screen) Class.forName("net.irisshaders.iris.gui.screen.ShaderPackScreen").getConstructor(Screen.class).newInstance(parent);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            AfterglowMod.LOGGER.warn("Could not open Iris's shader pack screen ({})", e.toString());
            return null;
        }
    }
}
