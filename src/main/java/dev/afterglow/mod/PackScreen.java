package dev.afterglow.mod;

import com.mojang.blaze3d.Blaze3D;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Where a player picks a shader pack and switches shaders on and off, laid out as Iris's screen is: the switch at
 * the top of the list, the pack in use in yellow, and Cancel, Apply and Done. Nothing changes until Apply or Done;
 * Cancel leaves everything as it was. Packs dropped on the screen are copied into the shaderpacks folder.
 */
final class PackScreen extends Screen {
    private static final Component SELECT = Component.literal("Select").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC);
    private static final Component DROP_HINT =
        Component.literal("+ Drag and Drop Shader Packs to add").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC);
    /** Iris's colours: the pack in use, and the packs while shaders are switched off. */
    private static final int APPLIED_COLOUR = 0xFFFFF263;
    private static final int OFF_COLOUR = 0xFFA2A2A2;
    private static final int ROW_HEIGHT = 20;

    private final Screen parent;
    private final PackManager packs;
    private final Component version;
    private PackList list;
    private Button settings;
    private Button openFolder;
    private Button cancel;
    private Button apply;
    private Button done;
    /** In a world: hides everything but itself, so the pack just applied can be seen. */
    private Button hide;
    private boolean hidden;
    /** The switch as set on this screen; applied with the selected pack. */
    private boolean on;
    /** The pack in use, as last applied. */
    private String applied;
    private Component notice;
    private int noticeTicks;
    private WatchService watcher;
    private WatchKey watchKey;

    /** parent is the screen it was opened from, shown again when it closes; null in a world with no screen open. */
    PackScreen(Screen parent, PackManager packs) {
        super(Component.literal("Shader Packs"));
        this.parent = parent;
        this.packs = packs;
        this.on = packs.shadersOn();
        this.applied = packs.currentPack();
        String modVersion = FabricLoader.getInstance().getModContainer("afterglow")
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("");
        this.version = Component.literal("Afterglow " + modVersion).withStyle(ChatFormatting.GRAY);
    }

    @Override
    protected void init() {
        list = addRenderableWidget(new PackList(minecraft));
        openFolder = addRenderableWidget(FlatWidgets.button(Component.literal("Open Shader Pack Folder..."), button -> openFolder(), 150));
        settings = addRenderableWidget(FlatWidgets.button(Component.literal("Shader Pack Settings..."), button -> openSettings(), 150));
        cancel = addRenderableWidget(FlatWidgets.button(CommonComponents.GUI_CANCEL, button -> cancel(), 100));
        apply = addRenderableWidget(FlatWidgets.button(Component.literal("Apply"), button -> apply(), 100));
        done = addRenderableWidget(FlatWidgets.button(CommonComponents.GUI_DONE, button -> onClose(), 100));
        if (minecraft.level != null) {
            hide = addRenderableWidget(FlatWidgets.button(Component.literal("Hide"), button -> setHidden(!hidden), 40));
            hide.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                Component.literal("Hide this screen to see the pack (F1); Escape shows it again")));
        }
        watchFolder();
        repositionElements();
        updateButtons();
    }

    @Override
    protected void repositionElements() {
        if (list == null) {
            return;
        }
        list.updateSizeAndPosition(width, height - 32 - 58, 32);
        int centre = width / 2;
        openFolder.setPosition(centre - 154, height - 51);
        settings.setPosition(centre + 4, height - 51);
        cancel.setPosition(centre - 154, height - 27);
        apply.setPosition(centre - 50, height - 27);
        done.setPosition(centre + 54, height - 27);
        if (hide != null) {
            // Right of the buttons when there is room, as on Iris; at the edge of a narrow window.
            int free = width - (centre + 154);
            hide.setPosition(free > 56 ? centre + 154 + (free - 40) / 2 : width - 44, height - 39);
        }
        setHidden(hidden);
    }

    /** Hides every widget but the switch that brings them back; the screen draws no background meanwhile. */
    private void setHidden(boolean hide) {
        hidden = hide;
        for (net.minecraft.client.gui.components.AbstractWidget widget : new net.minecraft.client.gui.components.AbstractWidget[] {
                list, openFolder, settings, cancel, apply, done}) {
            if (widget != null) {
                widget.visible = !hide;
            }
        }
        if (this.hide != null) {
            this.hide.setMessage(Component.literal(hide ? "Show" : "Hide"));
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (!hidden) {
            super.extractBackground(graphics, mouseX, mouseY, delta);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (hide != null && event.isEscape() && hidden) {
            setHidden(false);
            return true;
        }
        // F1, the game's own key for hiding the HUD, as on Iris.
        if (hide != null && event.key() == 58) {
            setHidden(!hidden);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        if (hidden) {
            return;
        }
        graphics.centeredText(font, title, width / 2, 8, -1);
        String problem = on && applied.equals(packs.currentPack()) ? packs.problem() : null;
        if (noticeTicks > 0 && notice != null) {
            graphics.centeredText(font, notice, width / 2, 21, -1);
        } else if (problem != null) {
            // Why the pack in use is not running, or not all of it, in a line; all of it under the pointer.
            String line = font.width(problem) > width - 40 ? font.plainSubstrByWidth(problem, width - 52) + "..." : problem;
            graphics.centeredText(font, Component.literal(line).withStyle(ChatFormatting.RED), width / 2, 21, -1);
            int half = font.width(line) / 2;
            if (mouseY >= 19 && mouseY < 31 && Math.abs(mouseX - width / 2) <= half) {
                graphics.setTooltipForNextFrame(font.split(Component.literal(problem), Math.min(300, width - 20)), mouseX, mouseY);
            }
        } else {
            graphics.centeredText(font, SELECT, width / 2, 21, -1);
        }
        graphics.text(font, version, 2, height - 10, -1);
    }

    @Override
    public void tick() {
        super.tick();
        if (noticeTicks > 0) {
            noticeTicks--;
        }
        if (watchKey != null) {
            // Packs added or removed while the screen is open appear and disappear, as on Iris.
            if (!watchKey.pollEvents().isEmpty()) {
                list.refresh();
            }
            if (!watchKey.reset()) {
                watchKey = null;
            }
        }
    }

    private void notify(Component text) {
        notice = text;
        noticeTicks = 100;
    }

    private void updateButtons() {
        PackList.PackEntry selected = list.selectedPack();
        settings.active = on && selected != null && !selected.missing;
        // Apply has something to do only when the switch or the pack differs from what is in use.
        apply.active = on != packs.shadersOn() || selected != null && !selected.name.equals(applied);
    }

    /** Takes the switch and the selected pack. */
    private void apply() {
        PackList.PackEntry selected = list.selectedPack();
        String pack = selected != null ? selected.name : applied;
        packs.choose(pack, on);
        applied = packs.currentPack();
        on = packs.shadersOn();
        updateButtons();
    }

    /**
     * The options of the selected pack. Options are kept for the pack in use only, so the choice made here is
     * applied first, as Iris does.
     */
    private void openSettings() {
        apply();
        if (packs.hasOptions()) {
            minecraft.gui.setScreen(packs.optionsScreen(this));
        } else {
            notify(Component.literal("This pack has no options").withStyle(ChatFormatting.ITALIC, ChatFormatting.YELLOW));
        }
    }

    private void openFolder() {
        Path folder = packs.shaderpacksFolder();
        try {
            Files.createDirectories(folder);
        } catch (IOException e) {
            AfterglowMod.LOGGER.warn("Could not create {}", folder, e);
        }
        Blaze3D.openPath(folder);
    }

    private void cancel() {
        close();
    }

    /** Done and Escape apply what was chosen, as on Iris; Cancel does not. */
    @Override
    public void onClose() {
        apply();
        close();
    }

    private void close() {
        stopWatching();
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void removed() {
        stopWatching();
        super.removed();
    }

    private void watchFolder() {
        if (watcher != null) {
            return;
        }
        Path folder = packs.shaderpacksFolder();
        if (!Files.isDirectory(folder)) {
            return;
        }
        try {
            watcher = FileSystems.getDefault().newWatchService();
            watchKey = folder.register(watcher, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_DELETE,
                StandardWatchEventKinds.ENTRY_MODIFY);
        } catch (IOException | RuntimeException e) {
            AfterglowMod.LOGGER.warn("Could not watch {} for new packs", folder, e);
            stopWatching();
        }
    }

    private void stopWatching() {
        if (watchKey != null) {
            watchKey.cancel();
            watchKey = null;
        }
        if (watcher != null) {
            try {
                watcher.close();
            } catch (IOException ignored) {
                // Nothing is left to release.
            }
            watcher = null;
        }
    }

    /** Packs dropped on the screen are copied into the shaderpacks folder; the one added is selected. */
    @Override
    public void onFilesDrop(List<Path> paths) {
        List<Path> dropped = paths.stream().filter(dev.afterglow.core.PackList::isPack).toList();
        if (dropped.isEmpty()) {
            notify(Component.literal(paths.size() == 1 ? paths.getFirst().getFileName() + " is not a shader pack"
                : "None of those are shader packs").withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
            return;
        }
        Path folder = packs.shaderpacksFolder();
        for (Path pack : dropped) {
            String name = pack.getFileName().toString();
            try {
                Files.createDirectories(folder);
                copy(pack, folder.resolve(name));
            } catch (FileAlreadyExistsException e) {
                notify(Component.literal(name + " is already in the shaderpacks folder").withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
                list.refresh();
                return;
            } catch (IOException | RuntimeException e) {
                AfterglowMod.LOGGER.warn("Could not copy {} into {}", pack, folder, e);
                notify(Component.literal("Could not add " + name + " (see the log)").withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
                list.refresh();
                return;
            }
        }
        list.refresh();
        String first = dropped.getFirst().getFileName().toString();
        if (dropped.size() == 1) {
            list.select(first);
            notify(Component.literal("Added " + first).withStyle(ChatFormatting.ITALIC, ChatFormatting.YELLOW));
        } else {
            notify(Component.literal("Added " + dropped.size() + " packs").withStyle(ChatFormatting.ITALIC, ChatFormatting.YELLOW));
        }
    }

    /** Copies a zip, or a folder with everything in it. The target must not exist. */
    private static void copy(Path from, Path to) throws IOException {
        if (Files.exists(to)) {
            throw new FileAlreadyExistsException(to.toString());
        }
        if (!Files.isDirectory(from)) {
            Files.copy(from, to);
            return;
        }
        try (Stream<Path> files = Files.walk(from)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                Path target = to.resolve(from.relativize(file).toString());
                if (Files.isDirectory(file)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
    }

    private final class PackList extends ObjectSelectionList<PackList.Row> {
        private final ToggleRow toggle = new ToggleRow();

        PackList(Minecraft minecraft) {
            super(minecraft, PackScreen.this.width, PackScreen.this.height - 32 - 58, 32, ROW_HEIGHT);
            refresh();
            PackEntry selected = selectedPack();
            if (selected != null) {
                centerScrollOn(selected);
            }
        }

        /** Rebuilds the rows from the folder, keeping the selection by name. */
        void refresh() {
            PackEntry before = selectedPack();
            String keep = before != null ? before.name : applied;
            clearEntries();
            List<String> names = packs.availablePacks();
            toggle.anyPacks = !names.isEmpty();
            addEntry(toggle);
            for (String name : names) {
                addEntry(new PackEntry(name, false));
            }
            // A pack that is chosen but no longer in the folder is still shown, so the choice can be seen.
            if (!applied.isEmpty() && !names.contains(applied)) {
                addEntry(new PackEntry(applied, true));
            }
            addEntry(new LabelRow(DROP_HINT));
            select(keep);
            if (settings != null) {
                updateButtons();
            }
        }

        void select(String name) {
            for (Row row : children()) {
                if (row instanceof PackEntry entry && entry.name.equals(name)) {
                    setSelected(entry);
                    return;
                }
            }
        }

        PackEntry selectedPack() {
            return getSelected() instanceof PackEntry entry ? entry : null;
        }

        @Override
        public void setSelected(Row row) {
            // Only packs can be selected: the switch and the hint are not choices.
            if (row == null || row instanceof PackEntry) {
                super.setSelected(row);
                if (settings != null) {
                    updateButtons();
                }
            }
        }

        @Override
        public int getRowWidth() {
            return Math.min(308, width - 50);
        }

        /** The selected pack in a lighter panel, as Iris shows it. */
        @Override
        protected void extractSelection(GuiGraphicsExtractor graphics, Row row, int colour) {
            FlatWidgets.panel(graphics, row.getContentX() - 2, row.getContentY() - 2, row.getContentWidth() + 4,
                row.getContentHeight() + 4, true, false);
        }

        abstract class Row extends ObjectSelectionList.Entry<Row> {
        }

        /** The switch, drawn as a button across the row: green when shaders are on, red when off. */
        final class ToggleRow extends Row {
            boolean anyPacks = true;

            private Component label() {
                if (!anyPacks) {
                    return Component.literal("No shader packs present").withStyle(ChatFormatting.GRAY);
                }
                MutableComponent state = on ? Component.literal("Enabled").withStyle(ChatFormatting.GREEN)
                    : Component.literal("Disabled").withStyle(ChatFormatting.RED);
                return Component.literal("Shaders: ").append(state);
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float delta) {
                FlatWidgets.panel(graphics, getContentX() - 2, getContentY() - 2, getContentWidth() + 4, getContentHeight() + 4,
                    hovered, !anyPacks);
                graphics.centeredText(font, label(), getContentXMiddle(), getContentYMiddle() - 4, -1);
            }

            private boolean flip() {
                if (!anyPacks) {
                    return false;
                }
                on = !on;
                minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0f));
                updateButtons();
                return true;
            }

            @Override
            public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
                return flip();
            }

            @Override
            public boolean keyPressed(KeyEvent event) {
                return event.isConfirmation() ? flip() : super.keyPressed(event);
            }

            @Override
            public Component getNarration() {
                return label();
            }
        }

        final class PackEntry extends Row {
            final String name;
            final boolean missing;

            PackEntry(String name, boolean missing) {
                this.name = name;
                this.missing = missing;
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float delta) {
                if (hovered && PackList.this.getSelected() != this) {
                    FlatWidgets.panel(graphics, getContentX() - 2, getContentY() - 2, getContentWidth() + 4, getContentHeight() + 4,
                        false, false);
                }
                String shown = missing ? name + " (missing)" : name;
                if (font.width(shown) > getRowWidth() - 8) {
                    shown = font.plainSubstrByWidth(shown, getRowWidth() - 14) + "...";
                }
                MutableComponent text = Component.literal(shown);
                if (hovered) {
                    text = text.withStyle(ChatFormatting.BOLD);
                }
                int colour = -1;
                if (on && name.equals(applied)) {
                    colour = APPLIED_COLOUR;
                }
                if (!on && !hovered) {
                    colour = OFF_COLOUR;
                }
                graphics.centeredText(font, text, getContentXMiddle(), getContentYMiddle() - 4, colour);
            }

            /** Picking a pack switches shaders on, as on Iris; a double click applies it. */
            private void choose() {
                PackList.this.setSelected(this);
                if (!on) {
                    on = true;
                    updateButtons();
                }
            }

            @Override
            public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
                choose();
                if (doubleClick) {
                    apply();
                }
                return true;
            }

            @Override
            public boolean keyPressed(KeyEvent event) {
                if (event.isConfirmation()) {
                    choose();
                    apply();
                    return true;
                }
                return super.keyPressed(event);
            }

            @Override
            public Component getNarration() {
                return Component.translatable("narrator.select", name);
            }
        }

        /** A line of text in the list that is not a choice. */
        final class LabelRow extends Row {
            private final Component text;

            LabelRow(Component text) {
                this.text = text;
            }

            @Override
            public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float delta) {
                graphics.centeredText(font, text, getContentXMiddle(), getContentYMiddle() - 4, -1);
            }

            @Override
            public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
                return false;
            }

            @Override
            public Component getNarration() {
                return text;
            }
        }
    }
}
