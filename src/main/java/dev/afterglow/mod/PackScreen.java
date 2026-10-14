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
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Where a player picks a shader pack and switches shaders on and off: the packs as a grid of cards, the switch at
 * the top right, and Cancel, Apply and Done at the foot. Nothing changes until Apply or Done; Cancel leaves
 * everything as it was. Packs dropped on the screen are copied into the shaderpacks folder.
 */
final class PackScreen extends Screen implements PackGrid.Host {
    private static final Component SELECT = Component.literal("Pick a pack, or drop one on this screen").withStyle(ChatFormatting.GRAY);
    private static final Component NO_PACKS =
        Component.literal("No shader packs yet: drop one on this screen or open the folder").withStyle(ChatFormatting.GRAY);
    /** The widest the header, grid and footer get, so they stay together on a wide window. */
    private static final int MAX_WIDTH = 620;
    private static final int HEADER = 36;
    private static final int FOOTER = 30;

    private final Screen parent;
    private final PackManager packs;
    private final Component version;
    private PackGrid grid;
    private Button toggle;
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
        this.version = Component.literal("Afterglow " + modVersion).withStyle(ChatFormatting.DARK_GRAY);
    }

    @Override
    protected void init() {
        String keep = grid != null ? grid.selectedName() : null;
        if (grid != null) {
            grid.close();
        }
        grid = addRenderableWidget(new PackGrid(minecraft, this, packs.shaderpacksFolder()));
        toggle = addRenderableWidget(FlatWidgets.toggle(Component.literal("Shaders"), () -> on, button -> flip(), 84));
        openFolder = addRenderableWidget(FlatWidgets.button(Component.literal("Open Folder..."), button -> openFolder(), 90));
        settings = addRenderableWidget(FlatWidgets.button(Component.literal("Pack Settings..."), button -> openSettings(), 90));
        cancel = addRenderableWidget(FlatWidgets.button(CommonComponents.GUI_CANCEL, button -> cancel(), 60));
        apply = addRenderableWidget(FlatWidgets.button(Component.literal("Apply"), button -> apply(), 60));
        done = addRenderableWidget(FlatWidgets.button(CommonComponents.GUI_DONE, button -> onClose(), 60));
        if (minecraft.level != null) {
            hide = addRenderableWidget(FlatWidgets.button(Component.literal("Hide"), button -> setHidden(!hidden), 40));
            hide.setTooltip(Tooltip.create(Component.literal("Hide this screen to see the pack (F1); Escape shows it again")));
        }
        watchFolder();
        repositionElements();
        refresh();
        if (keep != null) {
            grid.select(keep);
        }
        setFocused(grid);
        updateButtons();
    }

    /** Left edge of the header, grid and footer; the right edge is as far from the window's right. */
    private int left() {
        return Math.max(12, (width - MAX_WIDTH) / 2);
    }

    @Override
    protected void repositionElements() {
        if (grid == null) {
            return;
        }
        int left = left();
        int right = width - left;
        grid.place(left - 6, HEADER, right - left + 12, height - HEADER - FOOTER);
        toggle.setPosition(right - toggle.getWidth(), 8);
        if (hide != null) {
            hide.setPosition(toggle.getX() - 44, 8);
        }
        int y = height - FOOTER + 5;
        openFolder.setPosition(left, y);
        settings.setPosition(left + 94, y);
        done.setPosition(right - 60, y);
        apply.setPosition(right - 124, y);
        cancel.setPosition(right - 188, y);
        setHidden(hidden);
    }

    /** Hides every widget but the switch that brings them back; the screen draws no background meanwhile. */
    private void setHidden(boolean hide) {
        hidden = hide;
        for (AbstractWidget widget : new AbstractWidget[] {grid, toggle, openFolder, settings, cancel, apply, done}) {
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
            // The header and footer as darker bands, with a thin line where the grid starts and ends.
            graphics.fill(0, 0, width, HEADER - 2, 0x60000000);
            graphics.fill(0, HEADER - 2, width, HEADER - 1, 0x40FFFFFF);
            graphics.fill(0, height - FOOTER + 1, width, height - FOOTER + 2, 0x40FFFFFF);
            graphics.fill(0, height - FOOTER + 2, width, height, 0x60000000);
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
        int left = left();
        graphics.text(font, title, left, 7, -1);
        graphics.text(font, version, left + font.width(title) + 6, 7, -1);
        String problem = on && applied.equals(packs.currentPack()) ? packs.problem() : null;
        int lineWidth = toggle.getX() - (hide != null ? 48 : 4) - left;
        if (noticeTicks > 0 && notice != null) {
            graphics.text(font, notice, left, 19, -1);
        } else if (problem != null) {
            // Why the pack in use is not running, or not all of it, in a line; all of it under the pointer.
            String line = font.width(problem) > lineWidth ? font.plainSubstrByWidth(problem, lineWidth - 12) + "..." : problem;
            graphics.text(font, Component.literal(line).withStyle(ChatFormatting.RED), left, 19, -1);
            if (mouseY >= 17 && mouseY < 29 && mouseX >= left && mouseX <= left + font.width(line)) {
                graphics.setTooltipForNextFrame(font.split(Component.literal(problem), Math.min(300, width - 20)), mouseX, mouseY);
            }
        } else {
            graphics.text(font, grid.isEmpty() ? NO_PACKS : SELECT, left, 19, -1);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (noticeTicks > 0) {
            noticeTicks--;
        }
        if (watchKey != null) {
            // Packs added, changed or removed while the screen is open appear, change and disappear.
            if (!watchKey.pollEvents().isEmpty()) {
                grid.forget();
                refresh();
            }
            if (!watchKey.reset()) {
                watchKey = null;
            }
        }
    }

    private void refresh() {
        grid.setPacks(packs.availablePacks(), applied);
        updateButtons();
    }

    private void notify(Component text) {
        notice = text;
        noticeTicks = 100;
    }

    private void updateButtons() {
        String selected = grid.selectedName();
        toggle.active = !grid.isEmpty();
        settings.active = on && selected != null && !grid.selectedMissing();
        // Apply has something to do only when the switch or the pack differs from what is in use.
        apply.active = on != packs.shadersOn() || selected != null && !selected.equals(applied);
    }

    private void flip() {
        if (!grid.isEmpty()) {
            on = !on;
            updateButtons();
        }
    }

    @Override
    public boolean shadersOn() {
        return on;
    }

    @Override
    public String applied() {
        return applied;
    }

    /** Picking a pack switches shaders on, as on Iris; a double click or Enter applies it. */
    @Override
    public void picked(String name, boolean applyNow) {
        on = true;
        updateButtons();
        if (applyNow) {
            apply();
        }
    }

    @Override
    public void addPacks() {
        openFolder();
    }

    /** Takes the switch and the selected pack. */
    private void apply() {
        String selected = grid.selectedName();
        String pack = selected != null ? selected : applied;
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
        // The pack settings screen comes back here through init, which reads the thumbnails again.
        grid.close();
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
                refresh();
                return;
            } catch (IOException | RuntimeException e) {
                AfterglowMod.LOGGER.warn("Could not copy {} into {}", pack, folder, e);
                notify(Component.literal("Could not add " + name + " (see the log)").withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
                refresh();
                return;
            }
        }
        watchFolder();
        refresh();
        String first = dropped.getFirst().getFileName().toString();
        if (dropped.size() == 1) {
            grid.select(first);
            updateButtons();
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
}
