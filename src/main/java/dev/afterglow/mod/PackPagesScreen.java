package dev.afterglow.mod;

import com.mojang.blaze3d.platform.InputConstants;
import dev.afterglow.core.PackOptions;
import dev.afterglow.core.PackScreens;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * One of the pack's own option screens, laid out as the pack asks in shaders.properties: a grid of options,
 * links to further screens, and the profile button. The main screen applies the changes when it is left; a
 * screen under it only goes back.
 */
final class PackPagesScreen extends Screen {
    private static final int FOOTER_HEIGHT = 33;
    private static final int GAP = 6;
    private static final int MAX_CELL = 160;
    /** Options with this many values or fewer are buttons even where the pack asks for a slider. */
    private static final int MAX_CYCLED_VALUES = 3;
    private static final int MIN_CELL = 70;

    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private final Screen parent;
    private final OptionEdits edits;
    private final PackScreens.Page page;
    private final boolean main;
    private final List<Runnable> refreshers = new ArrayList<>();
    /** What the description panel says for each widget that has something to say. */
    private final java.util.Map<AbstractWidget, Component[]> comments = new java.util.IdentityHashMap<>();
    private final FlatWidgets.CommentPanel panel = new FlatWidgets.CommentPanel();
    private Grid grid;
    private Button apply;
    /** The header and footer: hidden while a slider is peeking. */
    private final List<AbstractWidget> chrome = new ArrayList<>();
    private final List<OptionSlider> sliders = new ArrayList<>();
    /** The live slider being dragged, if any: the screen makes way for the world so the change can be seen. */
    private OptionSlider peek;
    private net.minecraft.client.gui.components.StringWidget heading;

    PackPagesScreen(Screen parent, OptionEdits edits, String pageName) {
        super(pageName.equals(PackScreens.MAIN) ? Component.translatable("afterglow.options.title", edits.shownName) : Component.literal(edits.labels.screen(pageName)));
        this.parent = parent;
        this.edits = edits;
        this.page = edits.screens.page(pageName);
        this.main = pageName.equals(PackScreens.MAIN);
        this.layout.setFooterHeight(FOOTER_HEIGHT);
    }

    @Override
    protected void init() {
        heading = layout.addToHeader(new net.minecraft.client.gui.components.StringWidget(title, font));
        grid = layout.addToContents(new Grid(minecraft));
        LinearLayout buttons = layout.addToFooter(LinearLayout.horizontal().spacing(8));
        if (main) {
            buttons.addChild(FlatWidgets.button(Component.translatable("afterglow.options.all"),
                button -> minecraft.gui.setScreen(new PackOptionsScreen(this, edits, false)), 90));
            buttons.addChild(FlatWidgets.button(Component.translatable("afterglow.options.resetAll"), button -> {
                edits.resetAll();
                refresh();
            }, 90));
            apply = buttons.addChild(FlatWidgets.accentButton(Component.translatable("afterglow.screen.apply"), button -> {
                edits.apply();
                refresh();
            }, 90));
            buttons.addChild(FlatWidgets.button(CommonComponents.GUI_DONE, button -> onClose(), 90));
        } else {
            buttons.addChild(FlatWidgets.button(CommonComponents.GUI_BACK, button -> onClose(), 200));
        }
        layout.visitWidgets(this::addRenderableWidget);
        chrome.clear();
        layout.visitWidgets(widget -> {
            if (widget != grid) {
                chrome.add(widget);
            }
        });
        repositionElements();
    }

    /** Also run when a screen opened over this one is left: what was changed there shows here. */
    @Override
    protected void repositionElements() {
        // The button that opened a screen over this one must not stay lit when it is left.
        setFocused(null);
        layout.arrangeElements();
        if (grid != null) {
            grid.updateSize(width, layout);
        }
        refresh();
    }

    private void refresh() {
        refreshers.forEach(Runnable::run);
    }

    @Override
    public void tick() {
        super.tick();
        panel.tick();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        boolean pending = edits.pending();
        if (apply != null) {
            apply.active = pending;
        }
        if (heading != null) {
            heading.setMessage(main && pending ? title.copy().append(Component.translatable("afterglow.options.notApplied").withColor(OptionEdits.CHANGED)) : title);
        }
        peek = null;
        for (OptionSlider slider : sliders) {
            // The button can be let go somewhere the slider never hears of it.
            slider.held &= isDragging();
            if (slider.held && edits.live(slider.option)) {
                peek = slider;
            }
        }
        chrome.forEach(widget -> widget.visible = peek == null);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        if (peek == null) {
            panel.draw(graphics, font, width, height - FOOTER_HEIGHT);
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        // No blur and no shade while peeking: the world as it will look.
        if (peek == null) {
            super.extractBackground(graphics, mouseX, mouseY, delta);
        }
    }

    @Override
    public void onClose() {
        // Changes are kept, not applied: only Apply applies them (see PackManager.edits). Leaving the last page
        // shows the world with the applied values again.
        if (!(parent instanceof PackPagesScreen)) {
            edits.endPreview();
        }
        minecraft.gui.setScreen(parent);
    }

    private int columns() {
        return Math.max(1, page.columns());
    }

    private int cellWidth() {
        int columns = columns();
        return Math.max(MIN_CELL, Math.min(MAX_CELL, (width - 40 - (columns - 1) * GAP) / columns));
    }

    /** The page's cells in order: a widget, or null for an empty cell. */
    private List<AbstractWidget> cells() {
        List<AbstractWidget> cells = new ArrayList<>();
        for (PackScreens.Item item : page.items()) {
            switch (item.kind()) {
                case EMPTY -> cells.add(null);
                case PROFILE -> {
                    if (!edits.screens.profileNames().isEmpty()) {
                        Button button = FlatWidgets.button(Component.empty(), pressed -> {
                            edits.nextProfile();
                            refresh();
                        }, MAX_CELL);
                        refreshers.add(() -> button.setMessage(Component.translatable("afterglow.options.profile", edits.profileText())));
                        cells.add(button);
                    }
                }
                case LINK -> {
                    if (edits.screens.page(item.name()) != null) {
                        Button link = FlatWidgets.button(Component.literal(edits.labels.screen(item.name()) + "..."),
                            pressed -> minecraft.gui.setScreen(new PackPagesScreen(this, edits, item.name())), MAX_CELL);
                        comments.put(link, new Component[] {FlatWidgets.commentTitle(edits.labels.screen(item.name()), item.name()),
                            Component.literal(edits.labels.screenComment(item.name()))});
                        cells.add(link);
                    }
                }
                case OPTION -> {
                    // Something the pack names that is not an option here keeps its place, so the columns stay the pack's.
                    PackOptions.Option option = edits.option(item.name());
                    cells.add(option == null ? null : optionWidget(option));
                }
                case REST -> {
                    List<String> names = new ArrayList<>();
                    edits.options.forEach(option -> names.add(option.name()));
                    for (String name : edits.screens.unplaced(names)) {
                        cells.add(optionWidget(edits.option(name)));
                    }
                }
            }
        }
        return cells;
    }

    private AbstractWidget optionWidget(PackOptions.Option option) {
        AbstractWidget widget;
        // A slider jumps to where it is clicked and its right button resets it; an option with only a few values
        // reads as a switch (Off / On / High), so it cycles as a button: round and round, the right button back one.
        if (edits.screens.slider(option.name()) && !option.toggle() && option.allowed().size() > MAX_CYCLED_VALUES) {
            OptionSlider slider = new OptionSlider(option);
            refreshers.add(slider::refresh);
            sliders.add(slider);
            widget = slider;
        } else {
            Button button = FlatWidgets.button(Component.empty(), pressed -> {
                edits.step(option, 1);
                refresh();
            }, MAX_CELL);
            refreshers.add(() -> button.setMessage(edits.text(option)));
            widget = new OptionButton(button, option).button;
        }
        comments.put(widget, new Component[] {FlatWidgets.commentTitle(edits.labels.option(option.name()), option.name()),
            Component.literal(edits.labels.comment(option.name()))});
        return widget;
    }

    /** Remembers which option a cycling button belongs to, for the right mouse button. */
    private final List<OptionButton> optionButtons = new ArrayList<>();

    private final class OptionButton {
        final Button button;
        final PackOptions.Option option;

        OptionButton(Button button, PackOptions.Option option) {
            this.button = button;
            this.option = option;
            optionButtons.add(this);
        }
    }

    /**
     * A slider with one stop for each value the option may take, a mark at the pack's default, and the colours it
     * moves through when the pack gives it a track.
     */
    private final class OptionSlider extends FlatWidgets.FlatSlider {
        private final PackOptions.Option option;
        private final dev.afterglow.core.SliderTracks.Track track;
        /** The values as numbers, for the track; empty when one is not a number. */
        private final double[] numbers;

        OptionSlider(PackOptions.Option option) {
            super(MAX_CELL, Component.empty(), 0);
            this.option = option;
            this.track = edits.tracks.track(option.name());
            double[] numbers = new double[option.allowed().size()];
            try {
                for (int i = 0; i < numbers.length; i++) {
                    numbers[i] = Double.parseDouble(option.allowed().get(i));
                }
            } catch (NumberFormatException e) {
                numbers = new double[0];
            }
            this.numbers = numbers;
            refresh();
        }

        @Override
        protected int trackColor(double along) {
            if (track == null || numbers.length < 2) {
                return -1;
            }
            double at = along * (numbers.length - 1);
            int i = Math.min((int) at, numbers.length - 2);
            return track.color(along, numbers[i] + (numbers[i + 1] - numbers[i]) * (at - i));
        }

        @Override
        protected double notch() {
            int at = option.allowed().indexOf(option.defaultValue());
            return at < 0 ? -1 : at / (double) (option.allowed().size() - 1);
        }

        void reset() {
            edits.set(option, option.defaultValue());
            refresh();
        }

        void refresh() {
            int at = Math.max(0, option.allowed().indexOf(edits.value(option)));
            value = at / (double) (option.allowed().size() - 1);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(edits.text(option));
        }

        @Override
        protected void applyValue() {
            int at = (int) Math.round(value * (option.allowed().size() - 1));
            edits.set(option, option.allowed().get(Math.max(0, Math.min(option.allowed().size() - 1, at))));
        }
    }

    private final class Grid extends ContainerObjectSelectionList<Grid.Row> {
        Grid(Minecraft minecraft) {
            super(minecraft, PackPagesScreen.this.width, PackPagesScreen.this.height - 33 - FOOTER_HEIGHT, 33, 24);
            refreshers.clear();
            optionButtons.clear();
            sliders.clear();
            comments.clear();
            List<AbstractWidget> cells = cells();
            int columns = columns();
            boolean any = false;
            for (int start = 0; start < cells.size(); start += columns) {
                List<AbstractWidget> row = new ArrayList<>(cells.subList(start, Math.min(cells.size(), start + columns)));
                boolean empty = row.stream().allMatch(cell -> cell == null);
                // Packs open a screen with a row of nothing; a list that scrolls has no use for it.
                if (empty && !any) {
                    continue;
                }
                any = true;
                addEntry(new Row(row));
            }
        }

        @Override
        public int getRowWidth() {
            return columns() * cellWidth() + (columns() - 1) * GAP + 8;
        }

        @Override
        protected void extractListBackground(GuiGraphicsExtractor graphics) {
            if (peek == null) {
                super.extractListBackground(graphics);
            }
        }

        @Override
        protected void extractListSeparators(GuiGraphicsExtractor graphics) {
            if (peek == null) {
                super.extractListSeparators(graphics);
            }
        }

        @Override
        protected void extractScrollbar(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
            if (peek == null) {
                super.extractScrollbar(graphics, mouseX, mouseY);
            }
        }

        final class Row extends ContainerObjectSelectionList.Entry<Row> {
            private final List<AbstractWidget> cells;
            private final List<AbstractWidget> widgets;

            Row(List<AbstractWidget> cells) {
                this.cells = cells;
                this.widgets = cells.stream().filter(cell -> cell != null).toList();
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
                int cell = cellWidth();
                for (int i = 0; i < cells.size(); i++) {
                    AbstractWidget widget = cells.get(i);
                    if (widget != null) {
                        widget.setWidth(cell);
                        widget.setX(getContentX() + i * (cell + GAP));
                        widget.setY(getContentY() + (getContentHeight() - widget.getHeight()) / 2);
                        if (peek != null && widget != peek) {
                            continue;
                        }
                        widget.extractRenderState(graphics, mouseX, mouseY, a);
                        Component[] comment = comments.get(widget);
                        if (comment != null && widget.isHovered()) {
                            panel.hover(widget, comment[0], comment[1].getString());
                        }
                    }
                }
            }

            @Override
            public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
                if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
                    // The right button puts a slider back to the pack's default, and steps a button back.
                    for (OptionSlider slider : sliders) {
                        if (widgets.contains(slider) && slider.isMouseOver(event.x(), event.y())) {
                            slider.playDownSound(Minecraft.getInstance().getSoundManager());
                            slider.reset();
                            refresh();
                            return true;
                        }
                    }
                    for (OptionButton candidate : optionButtons) {
                        if (widgets.contains(candidate.button) && candidate.button.isMouseOver(event.x(), event.y())) {
                            candidate.button.playDownSound(Minecraft.getInstance().getSoundManager());
                            edits.step(candidate.option, -1);
                            refresh();
                            return true;
                        }
                    }
                }
                return super.mouseClicked(event, doubleClick);
            }

            @Override
            public List<? extends GuiEventListener> children() {
                return widgets;
            }

            @Override
            public List<? extends NarratableEntry> narratables() {
                return widgets;
            }
        }
    }
}
