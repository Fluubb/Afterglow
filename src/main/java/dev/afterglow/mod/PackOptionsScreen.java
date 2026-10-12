package dev.afterglow.mod;

import dev.afterglow.core.PackLabels;
import dev.afterglow.core.PackOptions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * The options of the loaded pack, one to a row: its name and a button that steps through its values (the right
 * mouse button steps back). An option that is not at the pack's default is shown in yellow. Applied on Done.
 */
final class PackOptionsScreen extends Screen {
    private static final int FOOTER_HEIGHT = 33;
    private static final int BUTTON_WIDTH = 130;
    private static final int CHANGED = 0xFFFFFF55;
    private static final int PLAIN = 0xFFFFFFFF;

    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private final Screen parent;
    private final PackManager packs;
    private final List<PackOptions.Option> options;
    private final PackLabels labels;
    /** Every option's value as the screen has it now, by name. */
    private final Map<String, String> values = new LinkedHashMap<>();
    private OptionList list;
    private EditBox search;

    PackOptionsScreen(Screen parent, PackManager packs) {
        super(Component.literal("Options of " + packs.currentPack()));
        this.parent = parent;
        this.packs = packs;
        this.options = packs.packOptions();
        this.labels = packs.packLabels();
        for (PackOptions.Option option : options) {
            values.put(option.name(), packs.optionValue(option));
        }
        this.layout.setFooterHeight(FOOTER_HEIGHT);
    }

    @Override
    protected void init() {
        LinearLayout header = layout.addToHeader(LinearLayout.vertical().spacing(4));
        header.defaultCellSetting().alignHorizontallyCenter();
        header.addChild(new StringWidget(title, font));
        String typed = search == null ? "" : search.getValue();
        search = header.addChild(new EditBox(font, 0, 0, 200, 15, Component.empty()));
        search.setHint(Component.literal("Search..."));
        search.setValue(typed);
        search.setResponder(text -> {
            if (list != null) {
                list.show(text);
            }
        });
        layout.setHeaderHeight(12 + 9 + 15);
        list = layout.addToContents(new OptionList(minecraft));
        list.show(typed);
        LinearLayout buttons = layout.addToFooter(LinearLayout.horizontal().spacing(8));
        buttons.addChild(Button.builder(Component.literal("Reset All"), button -> {
            for (PackOptions.Option option : options) {
                values.put(option.name(), option.defaultValue());
            }
            list.show(search.getValue());
        }).build());
        buttons.addChild(Button.builder(CommonComponents.GUI_DONE, button -> {
            packs.applyOptions(values);
            onClose();
        }).build());
        layout.visitWidgets(this::addRenderableWidget);
        repositionElements();
    }

    @Override
    protected void setInitialFocus() {
        if (search != null) {
            setInitialFocus(search);
        } else {
            super.setInitialFocus();
        }
    }

    @Override
    protected void repositionElements() {
        layout.arrangeElements();
        if (list != null) {
            list.updateSize(width, layout);
        }
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    private final class OptionList extends ContainerObjectSelectionList<OptionList.Row> {
        OptionList(Minecraft minecraft) {
            super(minecraft, PackOptionsScreen.this.width, PackOptionsScreen.this.height - 36 - FOOTER_HEIGHT, 36, 24);
        }

        /** The rows whose name or label contains the text; all of them for no text. */
        void show(String text) {
            String wanted = text.toLowerCase(Locale.ROOT);
            List<Row> rows = new ArrayList<>();
            for (PackOptions.Option option : options) {
                if (wanted.isEmpty() || option.name().toLowerCase(Locale.ROOT).contains(wanted)
                        || labels.option(option.name()).toLowerCase(Locale.ROOT).contains(wanted)) {
                    rows.add(new Row(option));
                }
            }
            replaceEntries(rows);
            setScrollAmount(0);
        }

        @Override
        public int getRowWidth() {
            return 340;
        }

        final class Row extends ContainerObjectSelectionList.Entry<Row> {
            private final PackOptions.Option option;
            private final Button button;

            Row(PackOptions.Option option) {
                this.option = option;
                this.button = Button.builder(Component.empty(), pressed -> step(1)).width(BUTTON_WIDTH).build();
                String comment = labels.comment(option.name());
                button.setTooltip(Tooltip.create(Component.literal(comment.isEmpty() ? option.name() : option.name() + ": " + comment)));
                refresh();
            }

            private boolean changed() {
                return !values.get(option.name()).equals(option.defaultValue());
            }

            private void step(int by) {
                List<String> allowed = option.allowed();
                int at = allowed.indexOf(values.get(option.name()));
                values.put(option.name(), allowed.get(Math.floorMod(at + by, allowed.size())));
                refresh();
            }

            private void refresh() {
                String value = values.get(option.name());
                String shown = option.toggle() ? (value.equals("true") ? "On" : "Off") : labels.value(option.name(), value);
                button.setMessage(Component.literal(shown).withColor(changed() ? CHANGED : PLAIN));
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
                String label = font.plainSubstrByWidth(labels.option(option.name()), getContentWidth() - BUTTON_WIDTH - 8);
                graphics.text(font, label, getContentX(), getContentYMiddle() - 9 / 2, changed() ? CHANGED : PLAIN);
                button.setX(getContentRight() - BUTTON_WIDTH);
                button.setY(getContentY() + (getContentHeight() - button.getHeight()) / 2);
                button.extractRenderState(graphics, mouseX, mouseY, a);
            }

            @Override
            public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
                if (event.button() == 1 && button.isMouseOver(event.x(), event.y())) {
                    button.playDownSound(Minecraft.getInstance().getSoundManager());
                    step(-1);
                    return true;
                }
                return super.mouseClicked(event, doubleClick);
            }

            @Override
            public List<? extends GuiEventListener> children() {
                return List.of(button);
            }

            @Override
            public List<? extends NarratableEntry> narratables() {
                return List.of(button);
            }
        }
    }
}
