package dev.afterglow.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

/**
 * Afterglow's three keys (open the shader pack screen, reload, shaders on/off) as key mappings in Options > Controls.
 *
 * <p>Without Iris they are Afterglow's own, under "Afterglow", defaulting to F8/F9/F10 (or to menuKey/reloadKey/
 * toggleKey in afterglow.json, from before the keys were in Controls).
 *
 * <p>With Iris installed there is one set of keys, Iris's, whichever renderer runs:
 * <ul>
 * <li>OpenGL: Iris runs packs and registers its keys; Afterglow registers none and handles none.</li>
 * <li>Vulkan: Iris stands aside and registers only its shader pack screen key (whose screen Afterglow's replaces, see
 * IrisScreenMixin). Afterglow registers Iris's reload and toggle keys under Iris's own names and category, so the
 * binding saved in options.txt ({@code key_iris.keybind.toggleShaders:…}) is the same one on both renderers.</li>
 * </ul>
 * Nothing is ever bound twice. Every step is optional: if a key cannot be registered, that key does nothing.
 */
public final class Keys {
    private Keys() {}

    static final String IRIS_MENU = "iris.keybind.shaderPackSelection";
    static final String IRIS_RELOAD = "iris.keybind.reload";
    static final String IRIS_TOGGLE = "iris.keybind.toggleShaders";
    /** Iris's default keys (SDL scancodes): R and K. */
    private static final int IRIS_RELOAD_DEFAULT = 21;
    private static final int IRIS_TOGGLE_DEFAULT = 14;

    private static KeyMapping menu;
    private static KeyMapping reload;
    private static KeyMapping toggle;
    /** True when the keys are Iris's: the menu key is then Iris's own mapping, found by name. */
    private static boolean iris;

    /**
     * Registers the keys; called once, from the client initialiser. irisRunsPacks: Iris is installed and runs packs
     * (OpenGL), so the keys are all Iris's.
     */
    static void register(AfterglowConfig defaults, boolean irisRunsPacks) {
        iris = IrisCompat.INSTALLED;
        if (irisRunsPacks) {
            return;
        }
        if (iris) {
            KeyMapping.Category category = irisCategory();
            reload = register(IRIS_RELOAD, IRIS_RELOAD_DEFAULT, category);
            toggle = register(IRIS_TOGGLE, IRIS_TOGGLE_DEFAULT, category);
            return;
        }
        KeyMapping.Category category;
        try {
            category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("afterglow", "keys"));
        } catch (RuntimeException e) {
            AfterglowMod.LOGGER.warn("Could not add Afterglow's key category; its keys are listed under Miscellaneous", e);
            category = KeyMapping.Category.MISC;
        }
        menu = register("key.afterglow.menu", defaults.menuKey, category);
        reload = register("key.afterglow.reload", defaults.reloadKey, category);
        toggle = register("key.afterglow.toggle", defaults.toggleKey, category);
    }

    /** Iris's "Iris" category, so the two keys sit beside its own; Miscellaneous if Iris has moved it. */
    private static KeyMapping.Category irisCategory() {
        try {
            return (KeyMapping.Category) Class.forName("net.irisshaders.iris.IrisVKOnly").getField("irisKeybindCategory").get(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            AfterglowMod.LOGGER.warn("Could not find Iris's key category ({}); Afterglow's keys are listed under Miscellaneous", e.toString());
            return KeyMapping.Category.MISC;
        }
    }

    private static KeyMapping register(String name, int defaultKey, KeyMapping.Category category) {
        try {
            return KeyMappingHelper.registerKeyMapping(new KeyMapping(name, InputConstants.Type.KEYBOARD, defaultKey, category));
        } catch (RuntimeException | LinkageError e) {
            // Most likely another mod (a newer Iris) registered the name already: use that mapping, found later by name.
            AfterglowMod.LOGGER.warn("Could not register the key {} ({}); using one of that name if there is one", name, e.toString());
            return null;
        }
    }

    private static KeyMapping find(KeyMapping registered, String name) {
        return registered != null ? registered : KeyMapping.get(name);
    }

    /** The menu key's mapping: Afterglow's own, or Iris's when Iris is installed; null if there is none. */
    static KeyMapping menu() {
        return iris ? KeyMapping.get(IRIS_MENU) : menu;
    }

    /** True once for each press of the reload key in the world (no screen open). */
    static boolean reloadPressed() {
        KeyMapping key = find(reload, iris ? IRIS_RELOAD : "key.afterglow.reload");
        return key != null && key.consumeClick();
    }

    /** True once for each press of the on/off key in the world (no screen open). */
    static boolean togglePressed() {
        KeyMapping key = find(toggle, iris ? IRIS_TOGGLE : "key.afterglow.toggle");
        return key != null && key.consumeClick();
    }

    /**
     * True once for each press of the menu key in the world. With Iris the press is Iris's to handle (it opens its
     * screen, which Afterglow's replaces), so this never takes it from Iris.
     */
    static boolean menuPressed() {
        return !iris && menu != null && menu.consumeClick();
    }

    /** Whether a key typed on a menu screen (title, pause) is the menu key. */
    static boolean isMenuKey(KeyEvent event) {
        KeyMapping key = menu();
        return key != null && !key.isUnbound() && key.matches(event);
    }

    /** The menu key's name as the player sees it ("F8"), for hints; null when it is unbound or unknown. */
    static net.minecraft.network.chat.Component menuKeyName() {
        KeyMapping key = menu();
        return key == null || key.isUnbound() ? null : key.getTranslatedKeyMessage();
    }
}
