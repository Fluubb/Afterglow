package dev.afterglow.mod;

import dev.afterglow.core.PackLabels;
import dev.afterglow.core.PackOptions;
import dev.afterglow.core.PackScreens;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;

/**
 * The options of the loaded pack while a player is changing them: one set of values shared by every option
 * screen that is open over another, applied once, when the first of them is left.
 */
final class OptionEdits {
    static final int CHANGED = 0xFFFFFF55;
    static final int PLAIN = 0xFFFFFFFF;

    final String packName;
    final List<PackOptions.Option> options;
    final PackLabels labels;
    final PackScreens screens;
    private final PackManager packs;
    private final Map<String, PackOptions.Option> byName = new LinkedHashMap<>();
    private final Map<String, String> values = new LinkedHashMap<>();

    OptionEdits(PackManager packs, String packName, List<PackOptions.Option> options, Map<String, String> set,
                PackLabels labels, PackScreens screens) {
        this.packs = packs;
        this.packName = packName;
        this.options = options;
        this.labels = labels;
        this.screens = screens;
        for (PackOptions.Option option : options) {
            byName.put(option.name(), option);
            values.put(option.name(), set.getOrDefault(option.name(), option.defaultValue()));
        }
    }

    /** An option by name, or null when the pack's screens name something that is not an option here. */
    PackOptions.Option option(String name) {
        return byName.get(name);
    }

    String value(PackOptions.Option option) {
        return values.get(option.name());
    }

    boolean changed(PackOptions.Option option) {
        return !value(option).equals(option.defaultValue());
    }

    void set(PackOptions.Option option, String value) {
        values.put(option.name(), value);
    }

    /** Moves an option on or back through its values, round and round. */
    void step(PackOptions.Option option, int by) {
        List<String> allowed = option.allowed();
        set(option, allowed.get(Math.floorMod(allowed.indexOf(value(option)) + by, allowed.size())));
    }

    void resetAll() {
        for (PackOptions.Option option : options) {
            values.put(option.name(), option.defaultValue());
        }
    }

    /** "Label: Value", yellow when the option is not at the pack's default. */
    Component text(PackOptions.Option option) {
        return Component.literal(labels.option(option.name()) + ": " + valueText(option)).withColor(changed(option) ? CHANGED : PLAIN);
    }

    String valueText(PackOptions.Option option) {
        String value = value(option);
        return option.toggle() ? (value.equals("true") ? "On" : "Off") : labels.value(option.name(), value);
    }

    /** The profile the values agree with, by its label; "Custom" when they agree with none. */
    String profileText() {
        String profile = screens.profileOf(values);
        return profile == null ? "Custom" : labels.profile(profile);
    }

    /** Sets what the next profile sets, of the options there are; the first profile after the last or after none. */
    void nextProfile() {
        List<String> names = screens.profileNames();
        if (names.isEmpty()) {
            return;
        }
        String next = names.get((names.indexOf(screens.profileOf(values)) + 1) % names.size());
        for (Map.Entry<String, String> setting : screens.profile(next).entrySet()) {
            PackOptions.Option option = byName.get(setting.getKey());
            if (option != null && option.allowed().contains(setting.getValue())) {
                values.put(option.name(), setting.getValue());
            }
        }
    }

    void apply() {
        packs.applyOptions(values);
    }

    private long savedAt = Long.MIN_VALUE;

    /**
     * Asks for a name and keeps the values on the screen as a patch of the pack. It becomes the patch in use: the
     * values are applied when the screens are left, as ever.
     */
    void savePatch(net.minecraft.client.gui.screens.Screen from) {
        dev.afterglow.core.PatchStore store = packs.patches();
        List<String> names = store.list(packName).stream().map(dev.afterglow.core.Patch::name).toList();
        net.minecraft.client.Minecraft.getInstance().gui.setScreen(new PatchNameScreen(from, "Save Patch", "Save",
            dev.afterglow.core.Patch.nextName(names), names, null, name -> {
                try {
                    store.save(new dev.afterglow.core.Patch(name, packName,
                        dev.afterglow.core.Patch.settings(values, options)));
                    packs.setActivePatch(name);
                    savedAt = net.minecraft.util.Util.getMillis();
                } catch (java.io.IOException | RuntimeException e) {
                    AfterglowMod.LOGGER.error("Could not save the patch {} of {}", name, packName, e);
                    savedAt = Long.MIN_VALUE + 1;
                }
            }));
    }

    /** The Save Patch button's label: says so for a few seconds after a patch is saved. */
    Component savePatchLabel() {
        if (savedAt == Long.MIN_VALUE + 1) {
            return Component.literal("Could not save").withColor(0xFFFF6B6B);
        }
        return net.minecraft.util.Util.getMillis() - savedAt < 2500 ? Component.literal("Saved ✓").withColor(PackList.ACCENT)
            : Component.literal("Save Patch...");
    }
}
