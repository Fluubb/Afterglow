package dev.afterglow.mod;

import dev.afterglow.core.Patch;
import java.util.Collection;
import java.util.function.Consumer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Asks for a patch's name in a small panel: the name ready to type over, a line
 * saying what saving will do, and Cancel and Save. Enter saves and Escape goes back.
 */
final class PatchNameScreen extends Screen {
    private static final int PANEL_WIDTH = 220;
    private static final int PANEL_HEIGHT = 92;

    private final Screen parent;
    private final String initial;
    /** Names already used for the pack, and the one being renamed (null when saving a new patch). */
    private final Collection<String> taken;
    private final String renaming;
    private final Consumer<String> onSave;
    private final String action;
    private final long openedAt = Util.getMillis();
    private EditBox name;
    private Button save;

    PatchNameScreen(Screen parent, String title, String action, String initial, Collection<String> taken, String renaming,
            Consumer<String> onSave) {
        super(Component.literal(title));
        this.parent = parent;
        this.action = action;
        this.initial = initial;
        this.taken = taken;
        this.renaming = renaming;
        this.onSave = onSave;
    }

    @Override
    protected void init() {
        int x = (width - PANEL_WIDTH) / 2;
        int y = (height - PANEL_HEIGHT) / 2;
        String value = name != null ? name.getValue() : initial;
        name = addRenderableWidget(new EditBox(font, x + 10, y + 24, PANEL_WIDTH - 20, 18, Component.translatable("afterglow.patchName.name")));
        name.setMaxLength(Patch.MAX_NAME_LENGTH);
        name.setValue(value);
        // All of it selected, so typing replaces the suggestion.
        name.moveCursorToEnd(false);
        name.setHighlightPos(0);
        name.setResponder(text -> updateSave());
        addRenderableWidget(FlatWidgets.button(CommonComponents.GUI_CANCEL, button -> onClose(), 96)).setPosition(x + 10,
            y + PANEL_HEIGHT - 28);
        save = addRenderableWidget(FlatWidgets.accentButton(Component.literal(action), button -> save(), 96));
        save.setPosition(x + PANEL_WIDTH - 106, y + PANEL_HEIGHT - 28);
        setInitialFocus(name);
        updateSave();
    }

    private String cleaned() {
        return Patch.cleanName(name.getValue());
    }

    /** The patch the name would replace, or null when it is free. */
    private String clash() {
        String wanted = cleaned();
        for (String other : taken) {
            if (other.equalsIgnoreCase(wanted) && (renaming == null || !other.equalsIgnoreCase(renaming))) {
                return other;
            }
        }
        return null;
    }

    private void updateSave() {
        // Saving may replace a patch; renaming onto another patch's name may not.
        save.active = !cleaned().isEmpty() && (renaming == null || clash() == null);
    }

    private void save() {
        if (!save.active) {
            return;
        }
        // Saved before going back, so the screen underneath shows the patch as it is rebuilt.
        onSave.accept(cleaned());
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation() && getFocused() == name) {
            save();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        // The game blurs what is behind a screen once a frame, so the screen underneath is not drawn again here.
        super.extractBackground(graphics, mouseX, mouseY, delta);
        float in = Motion.easeOut(openedAt, 0, 200);
        graphics.fill(0, 0, width, height, Motion.fade(0x90000000, in));
        int x = (width - PANEL_WIDTH) / 2;
        int y = (height - PANEL_HEIGHT) / 2 + Math.round((1 - in) * 6);
        graphics.fill(x, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, Motion.fade(0xF0141414, in));
        graphics.outline(x, y, PANEL_WIDTH, PANEL_HEIGHT, Motion.fade(0x40FFFFFF, in));
        graphics.fill(x, y, x + PANEL_WIDTH, y + 1, Motion.fade(PackList.ACCENT, in));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        int x = (width - PANEL_WIDTH) / 2;
        int y = (height - PANEL_HEIGHT) / 2;
        graphics.text(font, title, x + 10, y + 10, 0xFFFFFFFF);
        String clash = clash();
        String note;
        int colour;
        if (cleaned().isEmpty()) {
            note = I18n.get("afterglow.patchName.empty");
            colour = 0xFF8A8A8A;
        } else if (clash != null) {
            note = renaming != null ? I18n.get("afterglow.patchName.taken") : I18n.get("afterglow.patchName.replaces", clash);
            colour = renaming != null ? PackList.PROBLEM : 0xFFFFD27A;
        } else {
            note = "";
            colour = 0;
        }
        if (!note.isEmpty()) {
            graphics.text(font, font.plainSubstrByWidth(note, PANEL_WIDTH - 20), x + 10, y + 46, colour);
        }
    }
}
