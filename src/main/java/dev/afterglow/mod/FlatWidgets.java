package dev.afterglow.mod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The flat look of Afterglow's screens, as Iris draws its own and close to Sodium's: a dark see-through panel with
 * a thin light border, lighter when the pointer is on it and dim when it cannot be used.
 */
final class FlatWidgets {
    private FlatWidgets() {}

    static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, boolean hovered, boolean disabled) {
        panel(graphics, x, y, width, height, hovered ? 1 : 0, disabled);
    }

    /** hover runs from 0 to 1, so the panel can light up gradually. */
    static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, float hover, boolean disabled) {
        int fill = disabled ? 0x60000000 : Motion.mix(0x90000000, 0xA0505050, hover);
        int border = disabled ? 0xFF4A4A4A : Motion.mix(0xFFA0A0A0, 0xFFFFFFFF, hover);
        graphics.fill(x, y, x + width, y + height, fill);
        graphics.outline(x, y, width, height, border);
    }

    static Button button(Component message, Button.OnPress onPress, int width) {
        return new FlatButton(message, onPress, width, false);
    }

    /** A button in the accent colour while it can be used: the one that does what the screen is for. */
    static Button accentButton(Component message, Button.OnPress onPress, int width) {
        return new FlatButton(message, onPress, width, true);
    }

    /** Makes a flat button hop: up a little and back, to draw the eye to it. Nothing for another kind of button. */
    static void hop(Button button) {
        if (button instanceof FlatButton flat) {
            flat.hopStart = net.minecraft.util.Util.getMillis();
        }
    }

    /** How long a hop takes, and how high it goes, in GUI pixels. */
    private static final long HOP_MILLIS = 260;
    private static final float HOP_HEIGHT = 2.5f;

    /** A button drawn as a flat panel that lights up as the pointer comes onto it. */
    static final class FlatButton extends Button {
        private long hopStart = Long.MIN_VALUE;
        private final boolean accent;
        private final Motion hover = new Motion(0, 16);
        private final Motion usable = new Motion(1, 12);

        FlatButton(Component message, OnPress onPress, int width, boolean accent) {
            super(0, 0, width, 20, message, onPress, DEFAULT_NARRATION);
            this.accent = accent;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            hover.set(isHoveredOrFocused() && isActive());
            float lit = hover.get();
            usable.set(isActive());
            float glow = accent ? usable.get() : 0;
            long since = net.minecraft.util.Util.getMillis() - hopStart;
            float rise = hopStart == Long.MIN_VALUE || since >= HOP_MILLIS ? 0
                : (float) Math.sin(Math.PI * since / HOP_MILLIS) * HOP_HEIGHT;
            var pose = graphics.pose();
            pose.pushMatrix();
            pose.translate(0, -rise);
            panel(graphics, getX(), getY(), getWidth(), getHeight(), lit, !isActive() && glow <= 0);
            if (glow > 0) {
                // The accent fades in when there is something to do and out when there is not.
                int a = PackList.ACCENT;
                graphics.fill(getX(), getY(), getRight(), getBottom(), Motion.fade(a, glow * (0.16f + 0.14f * lit)));
                graphics.outline(getX(), getY(), getWidth(), getHeight(), Motion.fade(Motion.mix(a, 0xFFFFFFFF, lit * 0.5f), glow));
            }
            extractDefaultLabel(graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
            pose.popMatrix();
        }
    }

    static Button toggle(Component label, java.util.function.BooleanSupplier state, Button.OnPress onPress, int width) {
        return new FlatToggle(label, state, onPress, width);
    }

    /** A switch: its label, and a pill at the right that is green with the knob right when on, grey and left when off. */
    static final class FlatToggle extends Button {
        private final java.util.function.BooleanSupplier state;
        private final Motion hover = new Motion(0, 16);
        private Motion knob;

        FlatToggle(Component label, java.util.function.BooleanSupplier state, OnPress onPress, int width) {
            super(0, 0, width, 20, label, onPress, DEFAULT_NARRATION);
            this.state = state;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            boolean on = state.getAsBoolean() && isActive();
            if (knob == null) {
                knob = new Motion(on ? 1 : 0, 20);
            }
            // The knob slides across and the pill's colour follows it.
            knob.set(on);
            float k = knob.get();
            hover.set(isHoveredOrFocused() && isActive());
            panel(graphics, getX(), getY(), getWidth(), getHeight(), hover.get(), !isActive());
            net.minecraft.client.gui.Font font = net.minecraft.client.Minecraft.getInstance().font;
            graphics.text(font, getMessage(), getX() + 7, getY() + 6, isActive() ? 0xFFFFFFFF : 0xFF808080);
            int pillX = getRight() - 28;
            int pillY = getY() + 5;
            graphics.fill(pillX, pillY, pillX + 22, pillY + 10, Motion.mix(0xFF4A4A4A, 0xFF3FA34D, k));
            graphics.outline(pillX, pillY, 22, 10, Motion.mix(0xFF6A6A6A, 0xFF6FD67C, k));
            int knobX = pillX + 1 + Math.round(12 * k);
            graphics.fill(knobX, pillY + 1, knobX + 8, pillY + 9, isActive() ? 0xFFFFFFFF : 0xFF9A9A9A);
        }

        @Override
        protected net.minecraft.network.chat.MutableComponent createNarrationMessage() {
            return Component.empty().append(getMessage()).append(": ")
                .append(state.getAsBoolean() ? net.minecraft.network.chat.CommonComponents.OPTION_ON
                : net.minecraft.network.chat.CommonComponents.OPTION_OFF);
        }
    }

    /**
     * A slider drawn as a flat panel with a light handle. It may show colours along its foot (trackColor) and a
     * mark at its default (notch), which the handle covers when the slider is there.
     */
    abstract static class FlatSlider extends AbstractSliderButton {
        /** True from a click on the slider until the button is let go. */
        boolean held;

        FlatSlider(int width, Component message, double value) {
            super(0, 0, width, 20, message, value);
        }

        /** The colour (0xRRGGBB) of the track at a place along it, 0 to 1; negative for a plain track. */
        protected int trackColor(double along) {
            return -1;
        }

        /** Where along the slider its default lies, 0 to 1; negative for no mark. */
        protected double notch() {
            return -1;
        }

        @Override
        public void onClick(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
            held = true;
            super.onClick(event, doubleClick);
        }

        @Override
        public void onRelease(net.minecraft.client.input.MouseButtonEvent event) {
            held = false;
            super.onRelease(event);
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            boolean lit = isHoveredOrFocused();
            panel(graphics, getX(), getY(), getWidth(), getHeight(), lit, !active);
            if (trackColor(0) >= 0) {
                int left = getX() + 4;
                int right = getRight() - 4;
                int alpha = active ? 0xE0000000 : 0x70000000;
                for (int x = left; x < right; x += 2) {
                    graphics.fill(x, getBottom() - 4, Math.min(x + 2, right), getBottom() - 2,
                        alpha | trackColor((x - left + 1.0) / (right - left)));
                }
            }
            double notch = notch();
            if (notch >= 0) {
                int x = getX() + 4 + (int) Math.round(notch * (getWidth() - 8));
                graphics.fill(x, getY() + 1, x + 1, getY() + 4, 0xC0FFFFFF);
            }
            int handle = getX() + (int) (value * (getWidth() - 8));
            graphics.fill(handle, getY(), handle + 8, getY() + getHeight(), lit ? 0xC0A0A0A0 : 0xC0707070);
            graphics.outline(handle, getY(), 8, getHeight(), lit ? 0xFFFFFFFF : 0xFFC0C0C0);
            extractScrollingStringOverContents(graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE),
                getMessage(), 2);
            handleCursor(graphics);
        }
    }

    /**
     * The explanation of the option under the pointer, in a panel at the foot of the list once the pointer has
     * rested on it for half a second, as Iris shows a pack's option comments. Rows report what they draw under
     * the pointer each frame; the screen ticks the panel and draws it last.
     */
    static final class CommentPanel {
        private static final int WIDTH = 314;
        private static final int DELAY_TICKS = 10;

        private Object hovered;
        private Object hoveredThisFrame;
        private Component title;
        private String comment;
        private int ticks;

        /** Called while drawing a widget that is under the pointer. */
        void hover(Object widget, Component title, String comment) {
            hoveredThisFrame = widget;
            if (widget != hovered) {
                hovered = widget;
                this.title = title;
                this.comment = comment;
                ticks = 0;
            }
        }

        void tick() {
            if (hovered != null) {
                ticks++;
            }
        }

        /** Draws the panel above bottom, and forgets a widget the pointer has left. */
        void draw(GuiGraphicsExtractor graphics, Font font, int screenWidth, int bottom) {
            if (hoveredThisFrame == null) {
                hovered = null;
                ticks = 0;
            }
            hoveredThisFrame = null;
            if (hovered == null || ticks < DELAY_TICKS || comment == null || comment.isBlank()) {
                return;
            }
            List<FormattedCharSequence> body = new ArrayList<>();
            String text = comment.strip();
            if (text.endsWith(".")) {
                text = text.substring(0, text.length() - 1);
            }
            // Packs write their explanations as sentences on one line: one sentence a line reads better.
            for (String sentence : text.split("\\. +")) {
                body.addAll(font.split(Component.literal(sentence), WIDTH - 8));
            }
            int height = Math.max(30, 18 + body.size() * 10);
            int x = screenWidth / 2 - WIDTH / 2;
            int y = bottom - height - 4;
            graphics.fill(x, y, x + WIDTH, y + height, 0xDE000000);
            graphics.outline(x, y, WIDTH, height, 0xDEDEDEDE);
            graphics.text(font, title, x + 4, y + 4, -1);
            for (int i = 0; i < body.size(); i++) {
                graphics.text(font, body.get(i), x + 4, y + 16 + i * 10, -1);
            }
        }
    }

    /** An option's title for the panel: the pack's label, and the name of its define in grey. */
    static Component commentTitle(String label, String name) {
        Component title = Component.literal(label).withStyle(ChatFormatting.YELLOW);
        return label.equals(name) ? title : Component.empty().append(title).append(Component.literal("  " + name).withStyle(ChatFormatting.GRAY));
    }
}
