package dev.afterglow.mod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * The flat look of the shader pack screen, as Iris draws its screen and close to Sodium's own: a dark see-through
 * panel with a thin light border, lighter when the pointer is on it and dim when it cannot be used.
 */
final class FlatWidgets {
    private FlatWidgets() {}

    static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, boolean hovered, boolean disabled) {
        int fill = disabled ? 0x60000000 : hovered ? 0xA0505050 : 0x90000000;
        int border = disabled ? 0xFF4A4A4A : hovered ? 0xFFFFFFFF : 0xFFA0A0A0;
        graphics.fill(x, y, x + width, y + height, fill);
        graphics.outline(x, y, width, height, border);
    }

    static Button button(Component message, Button.OnPress onPress, int width) {
        return new FlatButton(message, onPress, width);
    }

    /** A button drawn as a flat panel. */
    static final class FlatButton extends Button {
        FlatButton(Component message, OnPress onPress, int width) {
            super(0, 0, width, 20, message, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            panel(graphics, getX(), getY(), getWidth(), getHeight(), isHoveredOrFocused(), !isActive());
            extractDefaultLabel(graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
        }
    }
}
