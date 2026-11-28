package dev.afterglow.mod;

import dev.afterglow.core.PackLabels;
import dev.afterglow.core.PackOptions;
import dev.afterglow.core.PackScreens;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/**
 * The options of the loaded pack while a player is changing them: one set of values shared by every option
 * screen, kept by PackManager when the screens are closed, and applied only by an Apply button.
 */
final class OptionEdits {
    static final int CHANGED = 0xFFFFFF55;
    static final int PLAIN = 0xFFFFFFFF;

    final String packName;
    /** The pack's name as screens show it: the built-in pack by its display name, not its internal one. */
    final String shownName;
    final List<PackOptions.Option> options;
    final PackLabels labels;
    final PackScreens screens;
    final dev.afterglow.core.SliderTracks tracks;
    private final PackManager packs;
    private final Map<String, PackOptions.Option> byName = new LinkedHashMap<>();
    private final Map<String, String> values = new LinkedHashMap<>();

    OptionEdits(PackManager packs, String packName, List<PackOptions.Option> options, Map<String, String> set,
                PackLabels labels, PackScreens screens, dev.afterglow.core.SliderTracks tracks) {
        this.packs = packs;
        this.packName = packName;
        this.shownName = dev.afterglow.core.BuiltinPack.isBuiltin(packName) ? dev.afterglow.core.BuiltinPack.DISPLAY_NAME : packName;
        this.options = options;
        this.labels = labels;
        this.screens = screens;
        this.tracks = tracks;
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

    /** True when the option changes live: the world shows it while it is being changed. */
    boolean live(PackOptions.Option option) {
        return packs.isMood(option.name());
    }

    boolean changed(PackOptions.Option option) {
        return !value(option).equals(option.defaultValue());
    }

    void set(PackOptions.Option option, String value) {
        values.put(option.name(), value);
        if (packs.isMood(option.name())) {
            packs.previewLive(values);
        }
    }

    /** The screens are closed: the world shows the applied values again; the edits are kept. */
    void endPreview() {
        packs.endPreview();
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
        packs.previewLive(values);
    }

    /** "Label: Value", yellow when the option is not at the pack's default. */
    Component text(PackOptions.Option option) {
        return Component.literal(labels.option(option.name()) + ": " + valueText(option)).withColor(changed(option) ? CHANGED : PLAIN);
    }

    String valueText(PackOptions.Option option) {
        String value = value(option);
        return option.toggle() ? (value.equals("true") ? I18n.get("options.on") : I18n.get("options.off")) : labels.value(option.name(), value);
    }

    /** The profile the values agree with, by its label; "Custom" when they agree with none. */
    String profileText() {
        String profile = screens.profileOf(values);
        return profile == null ? I18n.get("afterglow.options.custom") : labels.profile(profile);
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
        packs.previewLive(values);
    }

    void apply() {
        packs.applyOptions(values);
    }

    /** True when the values differ from what the pack runs with: Apply has something to do. */
    boolean pending() {
        for (PackOptions.Option option : options) {
            if (!value(option).equals(packs.optionValue(option))) {
                return true;
            }
        }
        return false;
    }
}
