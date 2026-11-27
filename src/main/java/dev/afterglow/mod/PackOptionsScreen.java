package dev.afterglow.mod;

import com.mojang.blaze3d.platform.InputConstants;
import dev.afterglow.core.PackOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Every option of the loaded pack in one list that can be searched, one to a row: its name and a button that
 * steps through its values (the right mouse button steps back). An option that is not at the pack's default is
 * shown in yellow. It is the whole options screen for a pack that lays out none of its own, and "All Options"
 * for one that does.
 */
final class PackOptionsScreen extends Screen {
    private static final int FOOTER_HEIGHT = 33;
    private static final int BUTTON_WIDTH = 130;

    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private final Screen parent;
    private final OptionEdits edits;
    /** True when this is the pack's only options screen (Done); false over the pack's own screens (Back). */
    private final boolean applies;
    private OptionList list;
    private EditBox search;
    private Button apply;
    private StringWidget heading;
    private final FlatWidgets.CommentPanel panel = new FlatWidgets.CommentPanel();

    PackOptionsScreen(Screen parent, OptionEdits edits, boolean applies) {
        super(Component.translatable(applies ? "afterglow.options.title" : "afterglow.options.allTitle", edits.shownName));
        this.parent = parent;
        this.edits = edits;
        this.applies = applies;
        this.layout.setFooterHeight(FOOTER_HEIGHT);
    }

    @Override
    protected void init() {
        LinearLayout header = layout.addToHeader(LinearLayout.vertical().spacing(4));
        header.defaultCellSetting().alignHorizontallyCenter();
        heading = header.addChild(new StringWidget(title, font));
        search = header.addChild(new EditBox(font, 0, 0, 200, 15, Component.empty()));
        search.setHint(Component.translatable("afterglow.options.search"));
        search.setResponder(text -> {
            if (list != null) {
                list.show(text);
            }
        });
        layout.setHeaderHeight(12 + 9 + 15);
        list = layout.addToContents(new OptionList(minecraft));
        list.show("");
        LinearLayout buttons = layout.addToFooter(LinearLayout.horizontal().spacing(8));
        buttons.addChild(FlatWidgets.button(Component.translatable("afterglow.options.resetAll"), button -> {
            edits.resetAll();
            list.show(search.getValue());
        }, 110));
        apply = buttons.addChild(FlatWidgets.accentButton(Component.translatable("afterglow.screen.apply"), button -> {
            edits.apply();
            list.show(search.getValue());
        }, 110));
        buttons.addChild(FlatWidgets.button(applies ? CommonComponents.GUI_DONE : CommonComponents.GUI_BACK, button -> onClose(), 110));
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
    public void tick() {
        super.tick();
        panel.tick();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        boolean pending = edits.pending();
        apply.active = pending;
        heading.setMessage(pending ? title.copy().append(Component.translatable("afterglow.options.notApplied").withColor(OptionEdits.CHANGED)) : title);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        panel.draw(graphics, font, width, height - FOOTER_HEIGHT);
    }

    @Override
    public void onClose() {
        // Changes are kept, not applied: only Apply applies them (see PackManager.edits). Opened as the pack's only
        // options screen, leaving it shows the world with the applied values again.
        if (applies) {
            edits.endPreview();
        }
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
            for (PackOptions.Option option : edits.options) {
                if (wanted.isEmpty() || option.name().toLowerCase(Locale.ROOT).contains(wanted)
                        || edits.labels.option(option.name()).toLowerCase(Locale.ROOT).contains(wanted)) {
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
                this.button = FlatWidgets.button(Component.empty(), pressed -> step(1), BUTTON_WIDTH);
                refresh();
            }

            private void step(int by) {
                edits.step(option, by);
                refresh();
            }

            private void refresh() {
                button.setMessage(Component.literal(edits.valueText(option))
                    .withColor(edits.changed(option) ? OptionEdits.CHANGED : OptionEdits.PLAIN));
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
                String label = font.plainSubstrByWidth(edits.labels.option(option.name()), getContentWidth() - BUTTON_WIDTH - 8);
                graphics.text(font, label, getContentX(), getContentYMiddle() - 9 / 2,
                    edits.changed(option) ? OptionEdits.CHANGED : OptionEdits.PLAIN);
                button.setX(getContentRight() - BUTTON_WIDTH);
                button.setY(getContentY() + (getContentHeight() - button.getHeight()) / 2);
                button.extractRenderState(graphics, mouseX, mouseY, a);
                if (hovered) {
                    panel.hover(this, FlatWidgets.commentTitle(edits.labels.option(option.name()), option.name()),
                        edits.labels.comment(option.name()));
                }
            }

            @Override
            public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
                if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT && button.isMouseOver(event.x(), event.y())) {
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
