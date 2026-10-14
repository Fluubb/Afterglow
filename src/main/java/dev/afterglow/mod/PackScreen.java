package dev.afterglow.mod;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Where a player picks a shader pack and switches shaders on and off. The choice is applied on Done. */
final class PackScreen extends Screen {
    private static final int FOOTER_HEIGHT = 53;
    private static final int NOTE_COLOUR = 0xFFBABABA;

    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private final Screen parent;
    private final PackManager packs;
    private final List<String> names;
    private PackList list;
    private Button toggle;
    private Button options;
    private boolean on;

    /** parent is the screen it was opened from, shown again when it closes; null in a world with no screen open. */
    PackScreen(Screen parent, PackManager packs) {
        super(Component.literal("Shader Packs"));
        this.parent = parent;
        this.packs = packs;
        this.names = packs.availablePacks();
        this.on = packs.shadersOn();
        this.layout.setFooterHeight(FOOTER_HEIGHT);
    }

    @Override
    protected void init() {
        layout.addTitleHeader(title, font);
        list = layout.addToContents(new PackList(minecraft));
        LinearLayout footer = layout.addToFooter(LinearLayout.vertical()).spacing(8);
        footer.defaultCellSetting().alignHorizontallyCenter();
        footer.addChild(new StringWidget(Component.literal(packs.screenNote()).withColor(NOTE_COLOUR), font));
        LinearLayout buttons = footer.addChild(LinearLayout.horizontal().spacing(8));
        toggle = buttons.addChild(Button.builder(toggleLabel(), button -> {
            on = !on;
            toggle.setMessage(toggleLabel());
        }).width(100).build());
        options = buttons.addChild(Button.builder(Component.literal("Options..."), button -> openOptions())
            .width(100).build());
        updateOptionsButton();
        buttons.addChild(Button.builder(CommonComponents.GUI_DONE, button -> done()).width(100).build());
        layout.visitWidgets(this::addRenderableWidget);
        repositionElements();
    }

    private Component toggleLabel() {
        return Component.literal("Shaders: " + (on ? "On" : "Off"));
    }

    @Override
    protected void repositionElements() {
        layout.arrangeElements();
        if (list != null) {
            list.updateSize(width, layout);
        }
    }

    private void updateOptionsButton() {
        PackList.Entry selected = list == null ? null : list.getSelected();
        options.active = selected != null && !selected.name.isEmpty();
        options.setMessage(Component.literal("Options..."));
    }

    /**
     * The options of the selected pack. Options are kept for the pack in use only, so a pack picked here
     * becomes the one in use first, as Done would make it.
     */
    private void openOptions() {
        PackList.Entry selected = list.getSelected();
        if (selected == null || selected.name.isEmpty()) {
            return;
        }
        if (!selected.name.equals(packs.currentPack()) || on != packs.shadersOn()) {
            packs.choose(selected.name, on);
        }
        if (packs.hasOptions()) {
            minecraft.gui.setScreen(packs.optionsScreen(this));
        } else {
            options.active = false;
            options.setMessage(Component.literal("No Options"));
        }
    }

    private void done() {
        PackList.Entry selected = list == null ? null : list.getSelected();
        packs.choose(selected == null ? packs.currentPack() : selected.name, on);
        onClose();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    private final class PackList extends ObjectSelectionList<PackList.Entry> {
        PackList(Minecraft minecraft) {
            super(minecraft, PackScreen.this.width, PackScreen.this.height - 33 - FOOTER_HEIGHT, 33, 18);
            String current = packs.currentPack();
            add(new Entry("", Component.literal("None")), current);
            for (String name : names) {
                add(new Entry(name, Component.literal(name)), current);
            }
            // A pack that is chosen but no longer in the folder is still shown, so the choice can be seen.
            if (getSelected() == null) {
                add(new Entry(current, Component.literal(current + " (missing)")), current);
            }
            centerScrollOn(getSelected());
        }

        @Override
        public void setSelected(Entry entry) {
            super.setSelected(entry);
            if (options != null) {
                updateOptionsButton();
            }
        }

        private void add(Entry entry, String current) {
            addEntry(entry);
            if (entry.name.equals(current)) {
                setSelected(entry);
            }
        }

        @Override
        public int getRowWidth() {
            return super.getRowWidth() + 50;
        }

        final class Entry extends ObjectSelectionList.Entry<Entry> {
            private final String name;
            private final Component label;

            Entry(String name, Component label) {
                this.name = name;
                this.label = label;
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
                graphics.centeredText(font, label, PackList.this.width / 2, getContentYMiddle() - 9 / 2, -1);
            }

            @Override
            public boolean keyPressed(KeyEvent event) {
                if (event.isSelection()) {
                    PackList.this.setSelected(this);
                    done();
                    return true;
                }
                return super.keyPressed(event);
            }

            @Override
            public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
                PackList.this.setSelected(this);
                if (doubleClick) {
                    done();
                }
                return super.mouseClicked(event, doubleClick);
            }

            @Override
            public Component getNarration() {
                return Component.translatable("narrator.select", label);
            }
        }
    }
}
