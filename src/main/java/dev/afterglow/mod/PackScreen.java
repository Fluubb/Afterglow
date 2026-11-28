package dev.afterglow.mod;

import com.mojang.blaze3d.Blaze3D;
import dev.afterglow.core.Patch;
import dev.afterglow.core.PatchStore;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Where a player picks a shader pack and switches shaders on and off: the packs as a list on the left, each with
 * the player's patches of it folding out beneath, the one selected large on the right, the switch at the top right
 * and Cancel, Apply and Done at the foot. Nothing changes until Apply or Done; Cancel leaves everything as it was.
 * A patch's menu (right click, or its three dots) renames, duplicates, updates, copies and deletes it. Packs dropped
 * on the screen are copied into the shaderpacks folder. Everything eases in and moves smoothly.
 */
final class PackScreen extends Screen implements PackList.Host {
    /** The widest the screen's contents get, so they stay together on a wide window. */
    private static final int MAX_WIDTH = 560;
    private static final int HEADER = 32;
    private static final int FOOTER = 32;
    private static final int GUTTER = 14;
    private static final int NOTICE_TICKS = 100;
    private static final int UNDO_TICKS = 160;

    private final Screen parent;
    private final PackManager packs;
    private final String version;
    private final long openedAt = Util.getMillis();
    /** The packs whose patches are shown, kept while the screen is open. */
    private final Set<String> expanded = new HashSet<>();
    /** Each pack's options and labels, read once while the screen is open, to say what a patch changes. */
    private final Map<String, PackManager.OptionCatalog> catalogs = new HashMap<>();
    private final Map<String, PackPreview.PatchView> patchViews = new HashMap<>();
    private PackList list;
    private PackPreview preview;
    private Button toggle;
    private Button settings;
    private Button savePatch;
    private Button cancel;
    private Button apply;
    private Button done;
    /** Shown with a problem: copy it for a bug report, and open the log it points to. */
    private Button copyError;
    private Button openLog;
    /** In a world: hides everything but itself, so the pack just applied can be seen. */
    private Button hide;
    private boolean hidden;
    /** The switch as set on this screen; applied with the selected pack. */
    private boolean on;
    /** The pack in use, as last applied, and its patch in use and whether its options have changed since. */
    private String applied;
    private String activePatch;
    private boolean modified;
    private String keepPack;
    private String keepPatch;
    private PopupMenu menu;
    private Component notice;
    private int noticeTicks;
    /** The patch deleted last, while it can be brought back, and whether it was the one in use. */
    private Patch deleted;
    private boolean deletedWasActive;
    private WatchService watcher;
    private WatchKey watchKey;

    /** parent is the screen it was opened from, shown again when it closes; null in a world with no screen open. */
    PackScreen(Screen parent, PackManager packs) {
        super(Component.translatable("afterglow.screen.title"));
        this.parent = parent;
        this.packs = packs;
        this.on = packs.shadersOn();
        this.applied = packs.currentPack();
        this.version = FabricLoader.getInstance().getModContainer("afterglow")
            .map(mod -> "Afterglow " + mod.getMetadata().getVersion().getFriendlyString()).orElse("Afterglow");
    }

    @Override
    protected void init() {
        if (list != null) {
            // What was selected stays selected, unless a patch just saved or renamed asked to be.
            if (keepPack == null) {
                keepPack = list.selectedName();
                keepPatch = list.selectedPatch();
            }
            list.close();
        }
        String wasActive = activePatch;
        refreshPatchState();
        if (activePatch != null && !activePatch.equals(wasActive)) {
            // A patch was just saved, or this is the first look: show it, selected, under its pack.
            expanded.add(applied);
            keepPack = applied;
            keepPatch = activePatch;
        }
        list = addRenderableWidget(new PackList(minecraft, this, packs.shaderpacksFolder()));
        preview = new PackPreview(font);
        // "Shader Toggle", so a player looking for the switch finds it by that name.
        Component toggleLabel = Component.translatable("afterglow.screen.shaders");
        toggle = addRenderableWidget(FlatWidgets.toggle(toggleLabel, () -> on, button -> flip(), font.width(toggleLabel) + 46));
        settings = addRenderableWidget(FlatWidgets.button(settingsLabel(false), button -> openSettings(), 96));
        savePatch = addRenderableWidget(FlatWidgets.button(Component.translatable("afterglow.screen.savePatch"), button -> savePatchPressed(), 96));
        cancel = addRenderableWidget(FlatWidgets.button(CommonComponents.GUI_CANCEL, button -> close(), 64));
        apply = addRenderableWidget(FlatWidgets.accentButton(Component.translatable("afterglow.screen.apply"), button -> apply(true), 64));
        done = addRenderableWidget(FlatWidgets.button(CommonComponents.GUI_DONE, button -> onClose(), 64));
        copyError = addRenderableWidget(FlatWidgets.button(Component.translatable("afterglow.screen.copyError"), button -> copyError(), 80));
        copyError.setTooltip(Tooltip.create(Component.translatable("afterglow.screen.copyError.tip")));
        openLog = addRenderableWidget(FlatWidgets.button(Component.translatable("afterglow.screen.openLog"), button -> openLog(), 72));
        openLog.setTooltip(Tooltip.create(Component.translatable("afterglow.screen.openLog.tip")));
        if (minecraft.level != null) {
            hide = addRenderableWidget(FlatWidgets.button(Component.translatable("afterglow.screen.hide"), button -> setHidden(!hidden), 40));
            hide.setTooltip(Tooltip.create(Component.translatable("afterglow.screen.hide.tip")));
        }
        menu = null;
        watchFolder();
        repositionElements();
        refresh();
        if (keepPack != null) {
            list.select(keepPack, keepPatch);
            keepPack = null;
            keepPatch = null;
        }
        showSelection();
        setFocused(list);
        updateButtons();
    }

    /** Left edge of the contents; the right edge is as far from the window's right. */
    private int left() {
        return Math.max(14, (width - MAX_WIDTH) / 2);
    }

    /** The width of the list; the preview has the rest. */
    private int listWidth() {
        return Math.clamp((width - 2 * left() - GUTTER) * 2 / 5, 120, 210);
    }

    /** "Pack Settings...", with a dot while changes made on the options screens wait. */
    private static Component settingsLabel(boolean waiting) {
        return waiting ? Component.translatable("afterglow.screen.packSettings").append(" •") : Component.translatable("afterglow.screen.packSettings");
    }

    /** The pack selected when the buttons were last brought up to date: a new one makes Pack Settings hop. */
    private String hoppedFor;

    @Override
    protected void repositionElements() {
        if (list == null) {
            return;
        }
        // Also run when a screen opened from here is left: the button that opened it must not stay lit.
        setFocused(null);
        menu = null;
        int left = left();
        int right = width - left;
        int top = HEADER + 8;
        int bottom = height - FOOTER - 6;
        int listWidth = listWidth();
        list.place(left, top, listWidth, bottom - top);
        int previewX = left + listWidth + GUTTER;
        preview.place(previewX, top, right - previewX, bottom - top);
        settings.setPosition(previewX, preview.buttonsY());
        savePatch.setPosition(previewX + settings.getWidth() + 4, preview.buttonsY());
        // At the left of the foot, where the version is shown otherwise: the pane is never wide enough beside Pack
        // Settings, and a small window has no room under the problem.
        copyError.setPosition(left, height - FOOTER + 6);
        openLog.setPosition(left + copyError.getWidth() + 4, height - FOOTER + 6);
        toggle.setPosition(right - toggle.getWidth(), 7);
        if (hide != null) {
            hide.setPosition(toggle.getX() - hide.getWidth() - 4, 7);
        }
        int y = height - FOOTER + 6;
        done.setPosition(right - done.getWidth(), y);
        apply.setPosition(done.getX() - apply.getWidth() - 4, y);
        cancel.setPosition(apply.getX() - cancel.getWidth() - 4, y);
        setHidden(hidden);
    }

    /** Hides every widget but the switch that brings them back; the screen draws no background meanwhile. */
    private void setHidden(boolean hide) {
        hidden = hide;
        if (hide) {
            menu = null;
        }
        for (AbstractWidget widget : new AbstractWidget[] {list, toggle, settings, savePatch, cancel, apply, done}) {
            if (widget != null) {
                widget.visible = !hide;
            }
        }
        showProblemButtons(hide ? null : shownProblem());
        if (this.hide != null) {
            this.hide.setMessage(Component.translatable(hide ? "afterglow.screen.show" : "afterglow.screen.hide"));
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (!hidden) {
            super.extractBackground(graphics, mouseX, mouseY, delta);
            // A soft shade over the whole window, and a hairline under the title that draws out from the middle.
            float in = Motion.easeOut(openedAt, 0, 300);
            graphics.fill(0, 0, width, height, Motion.fade(0x50000000, in));
            int middle = width / 2;
            int half = Math.round((width / 2 - left()) * Motion.easeOut(openedAt, 0, 500));
            graphics.fill(middle - half, HEADER, middle + half, HEADER + 1, 0x28FFFFFF);
            graphics.fill(middle - half, height - FOOTER, middle + half, height - FOOTER + 1, 0x18FFFFFF);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (menu != null) {
            // A click on the menu runs its action; anywhere else it only closes the menu.
            PopupMenu open = menu;
            menu = null;
            open.click(event.x(), event.y());
            return true;
        }
        if (overUndo(event.x(), event.y())) {
            undoDelete();
            return true;
        }
        if (!hidden && preview != null && preview.clicked(event.x(), event.y())) {
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (menu != null) {
            if (!menu.key(event)) {
                menu = null;
            }
            return true;
        }
        if (hide != null && event.isEscape() && hidden) {
            setHidden(false);
            return true;
        }
        // F1, the game's own key for hiding the HUD, as on Iris.
        if (hide != null && event.key() == 58) {
            setHidden(!hidden);
            return true;
        }
        if (!hidden && getFocused() == list && patchKeys(event)) {
            return true;
        }
        return super.keyPressed(event);
    }

    /** The keys for patches: copy, paste, rename (F2), delete and undo, as in a file browser. */
    private boolean patchKeys(KeyEvent event) {
        String pack = list.selectedName();
        String patch = list.selectedPatch();
        if (event.hasControlDown() && event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_Z && deleted != null) {
            undoDelete();
            return true;
        }
        if (event.isPaste() && pack != null) {
            pastePatch(pack);
            return true;
        }
        if (patch == null) {
            return false;
        }
        if (event.isCopy()) {
            copyPatch(pack, patch);
            return true;
        }
        if (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_F2) {
            renamePatch(pack, patch);
            return true;
        }
        if (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_DELETE) {
            deletePatch(pack, patch);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // The load log scrolls under the pointer; everywhere else, as the screen would.
        if (!hidden && menu == null && preview != null && preview.scrolled(mouseX, mouseY, scrollY)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        // The rows and buttons under an open menu do not light up for the pointer.
        int pointerX = menu != null ? -1 : mouseX;
        int pointerY = menu != null ? -1 : mouseY;
        super.extractRenderState(graphics, pointerX, pointerY, delta);
        if (hidden) {
            return;
        }
        int left = left();
        float in = Motion.easeOut(openedAt, 0, 350);
        graphics.text(font, title, left, 13 - Math.round((1 - in) * 4), Motion.fade(0xFFFFFFFF, in));

        showSelection();
        String selected = list.selectedName();
        String patch = list.selectedPatch();
        boolean inUse = packs.shadersOn() && selected != null && selected.equals(applied)
            && (patch == null || patch.equals(activePatch));
        boolean loaded = inUse && on && applied.equals(packs.currentPack());
        String problem = shownProblem();
        showProblemButtons(problem);
        preview.draw(graphics, on, inUse, patch != null && modified, problem, loaded ? packs.loadLog() : null, list.isEmpty(),
            patchView(selected, patch),
            Motion.easeOut(openedAt, 120, 380), pointerX, pointerY);

        // The foot: a notice for a moment when there is one, fading out, and otherwise the version, faintly.
        int footY = height - FOOTER + 12;
        boolean footTaken = copyError.visible;
        if (noticeTicks > 0 && notice != null) {
            float fade = Math.min(1, (noticeTicks - delta) / 20f);
            int colour = overUndo(mouseX, mouseY) ? 0xFFFFFFFF : 0xFFE0E0E0;
            graphics.text(font, notice, left, footY, Motion.fade(colour, fade));
            if (deleted != null) {
                int x = left + font.width(notice) + 6;
                graphics.text(font, undoLabel(), x, footY, Motion.fade(PackList.ACCENT, fade));
                if (overUndo(mouseX, mouseY)) {
                    graphics.fill(x, footY + 9, x + font.width(undoLabel()), footY + 10, Motion.fade(PackList.ACCENT, fade));
                }
            }
        } else if (!footTaken) {
            graphics.text(font, version, left, footY, Motion.fade(0xFF5A5A5A, in));
        }
        if (menu != null) {
            menu.draw(graphics, mouseX, mouseY);
        }
    }

    private static Component undoLabel() {
        return Component.translatable("afterglow.screen.undo");
    }

    /** Whether the pointer is on the Undo after a deleted patch's notice. */
    private boolean overUndo(double mouseX, double mouseY) {
        if (deleted == null || noticeTicks <= 0 || notice == null || hidden) {
            return false;
        }
        int x = left() + font.width(notice) + 6;
        int y = height - FOOTER + 12;
        return mouseX >= x - 2 && mouseX < x + font.width(undoLabel()) + 2 && mouseY >= y - 3 && mouseY < y + 11;
    }

    /** The preview follows the selection: the pack, or its patch. */
    private void showSelection() {
        preview.show(list.selectedPack(), list.selectedPatch());
    }

    @Override
    public void tick() {
        super.tick();
        if (noticeTicks > 0 && --noticeTicks == 0) {
            deleted = null;
        }
        if (watchKey != null) {
            // Packs added, changed or removed while the screen is open appear, change and disappear.
            if (!watchKey.pollEvents().isEmpty()) {
                list.forget();
                refresh();
            }
            if (!watchKey.reset()) {
                watchKey = null;
            }
        }
        // The selection can move without a pick, as when a pack folds its patches away.
        updateButtons();
    }

    private void refresh() {
        list.setPacks(packs.availablePacks(), applied);
        updateButtons();
    }

    private void notify(Component text) {
        notice = text;
        noticeTicks = NOTICE_TICKS;
        deleted = null;
    }

    /** Reads which patch the pack in use runs, and whether its options have changed since. */
    private void refreshPatchState() {
        activePatch = packs.activePatch();
        modified = activePatch != null && packs.patchModified();
        patchViews.clear();
    }

    /** After a patch is saved, renamed or deleted: the list, what is in use, and the buttons. */
    private void patchesChanged() {
        refreshPatchState();
        list.refreshPatches();
        updateButtons();
    }

    private void updateButtons() {
        String selected = list.selectedName();
        // A pack picked in the list makes Pack Settings hop, so it is easy to find; not the one shown on opening.
        if (selected != null && hoppedFor != null && !selected.equals(hoppedFor)) {
            FlatWidgets.hop(settings);
        }
        if (selected != null) {
            hoppedFor = selected;
        }
        String patch = list.selectedPatch();
        toggle.active = !list.isEmpty();
        settings.active = on && selected != null && !list.selectedMissing();
        boolean current = selected != null && selected.equals(packs.currentPack());
        // Changes made on the options screens and not applied are kept; the dot says so.
        settings.setMessage(settingsLabel(current && packs.hasUnappliedEdits()));
        if (patch != null) {
            // On a patch, the second button keeps the options in use in it again.
            savePatch.setMessage(Component.translatable("afterglow.screen.updatePatch"));
            savePatch.active = current && patch.equals(activePatch) && modified;
            setTip(savePatch, (savePatch.active
                ? I18n.get("afterglow.screen.updatePatch.tip")
                : patch.equals(activePatch) ? I18n.get("afterglow.screen.updatePatch.same") : I18n.get("afterglow.screen.updatePatch.notApplied")));
        } else {
            savePatch.setMessage(Component.translatable("afterglow.screen.savePatch"));
            savePatch.active = current && !list.selectedMissing();
            setTip(savePatch, (savePatch.active
                ? I18n.get("afterglow.screen.savePatch.tip") : I18n.get("afterglow.screen.savePatch.notApplied")));
        }
        // Apply has something to do when the switch, the pack, or the patch differs from what is in use, or the
        // options have moved away from the patch selected, which Apply then puts back.
        apply.active = on != packs.shadersOn() || selected != null && !selected.equals(applied)
            || on && patch != null && (!patch.equals(activePatch) || modified);
    }

    /** Why the pack selected and in use is not running, or null: what the preview shows in red. */
    private String shownProblem() {
        if (list == null) {
            return null;
        }
        String selected = list.selectedName();
        String patch = list.selectedPatch();
        boolean inUse = packs.shadersOn() && selected != null && selected.equals(applied)
            && (patch == null || patch.equals(activePatch));
        return inUse && on && applied.equals(packs.currentPack()) ? packs.problem() : null;
    }

    private void showProblemButtons(String problem) {
        if (copyError != null) {
            // They step aside while a notice is shown in the foot ("Copied the error…"), and come back after.
            boolean show = problem != null && !hidden && !(noticeTicks > 0 && notice != null);
            copyError.visible = show;
            openLog.visible = show;
        }
    }

    /** The problem, with what a bug report needs to make sense of it, on the clipboard. */
    private void copyError() {
        String problem = packs.problem();
        if (problem == null) {
            return;
        }
        String text = version + ", " + packs.rendererName() + "\nPack: " + packs.currentPack() + "\n" + problem;
        minecraft.keyboardHandler.setClipboard(text);
        notify(Component.translatable("afterglow.screen.copyError.done").withStyle(ChatFormatting.ITALIC));
    }

    /** The game's log, where the details of a failure are: the file itself, or its folder when there is none. */
    private void openLog() {
        Path logs = FabricLoader.getInstance().getGameDir().resolve("logs");
        Path latest = logs.resolve("latest.log");
        Blaze3D.openPath(Files.isRegularFile(latest) ? latest : logs);
    }

    private final Map<Button, String> tips = new HashMap<>();

    /** Sets a button's tooltip, only when its text changes, so it is not made again every tick. */
    private void setTip(Button button, String text) {
        if (!text.equals(tips.get(button))) {
            tips.put(button, text);
            button.setTooltip(Tooltip.create(Component.literal(text)));
        }
    }

    private void flip() {
        if (!list.isEmpty()) {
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

    @Override
    public boolean appliedHasProblem() {
        return applied.equals(packs.currentPack()) && packs.problem() != null;
    }

    @Override
    public String activePatch() {
        return activePatch;
    }

    @Override
    public boolean patchModified() {
        return modified;
    }

    @Override
    public List<String> patches(String pack) {
        return packs.patches().list(pack).stream().map(Patch::name).toList();
    }

    @Override
    public Set<String> expanded() {
        return expanded;
    }

    @Override
    public long openedAt() {
        return openedAt;
    }

    /** Picking a pack or patch switches shaders on, as on Iris; a double click or Enter applies it. */
    @Override
    public void picked(String pack, String patch, boolean applyNow) {
        on = true;
        updateButtons();
        if (applyNow) {
            apply(true);
        }
    }

    @Override
    public void addPacks() {
        openFolder();
    }

    /**
     * Takes the switch and the selected pack, with the selected patch's options. Done and Escape apply too, but a
     * patch already in use is applied again only by Apply itself, as that puts back options changed since.
     */
    private void apply(boolean pressed) {
        String selected = list.selectedName();
        String pack = selected != null ? selected : applied;
        String patch = list.selectedPatch();
        boolean again = pack.equals(applied) && patch != null && patch.equals(activePatch);
        if (on && patch != null && (pressed || !again)) {
            if (!packs.applyPatch(pack, patch)) {
                notify(Component.translatable("afterglow.notice.applyFailed", patch).withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
            }
        } else {
            packs.choose(pack, on);
        }
        applied = packs.currentPack();
        on = packs.shadersOn();
        refreshPatchState();
        updateButtons();
    }

    /**
     * The options of the selected pack. Options are kept for the pack in use only, so the choice made here is
     * applied first, as Iris does.
     */
    private void openSettings() {
        apply(false);
        if (packs.hasOptions()) {
            minecraft.gui.setScreen(packs.optionsScreen(this));
        } else {
            notify(Component.translatable("afterglow.notice.noOptions").withStyle(ChatFormatting.ITALIC, ChatFormatting.YELLOW));
        }
    }

    // ---- patches ----

    private PatchStore store() {
        return packs.patches();
    }

    private void savePatchPressed() {
        String pack = list.selectedName();
        String patch = list.selectedPatch();
        if (pack == null) {
            return;
        }
        if (patch != null) {
            updatePatch(pack, patch);
        } else {
            saveCurrentAsPatch(pack);
        }
    }

    /** Asks for a name and keeps the options the pack in use runs with as a new patch of it. */
    private void saveCurrentAsPatch(String pack) {
        List<String> names = patches(pack);
        minecraft.gui.setScreen(new PatchNameScreen(this, I18n.get("afterglow.patchName.saveTitle"), I18n.get("afterglow.patchName.save"), Patch.nextName(names), names, null, name -> {
            if (write(new Patch(name, pack, packs.currentSettings()))) {
                packs.setActivePatch(name);
                expanded.add(pack);
                keepPack = pack;
                keepPatch = name;
                notify(Component.translatable("afterglow.notice.saved", name).withStyle(ChatFormatting.ITALIC));
            }
        }));
    }

    /** Keeps the options the pack in use runs with in the patch, in place of what it had. */
    private void updatePatch(String pack, String patch) {
        if (!pack.equals(packs.currentPack())) {
            return;
        }
        if (write(new Patch(patch, pack, packs.currentSettings()))) {
            packs.setActivePatch(patch);
            patchesChanged();
            notify(Component.translatable("afterglow.notice.updated", patch).withStyle(ChatFormatting.ITALIC));
        }
    }

    private boolean write(Patch patch) {
        try {
            store().save(patch);
            patchesChanged();
            return true;
        } catch (IOException | RuntimeException e) {
            AfterglowMod.LOGGER.error("Could not save the patch {} of {}", patch.name(), patch.pack(), e);
            notify(Component.translatable("afterglow.notice.saveFailed", patch.name()).withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
            return false;
        }
    }

    private void renamePatch(String pack, String patch) {
        List<String> names = patches(pack);
        minecraft.gui.setScreen(new PatchNameScreen(this, I18n.get("afterglow.patchName.renameTitle"), I18n.get("afterglow.patchName.rename"), patch, names, patch, name -> {
            if (name.equals(patch)) {
                return;
            }
            try {
                store().rename(pack, patch, name);
            } catch (IOException | RuntimeException e) {
                AfterglowMod.LOGGER.error("Could not rename the patch {} of {}", patch, pack, e);
                notify(Component.translatable("afterglow.notice.renameFailed", patch).withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
                return;
            }
            if (pack.equals(packs.currentPack()) && patch.equals(packs.activePatch())) {
                packs.setActivePatch(name);
            }
            keepPack = pack;
            keepPatch = name;
            patchesChanged();
        }));
    }

    private void duplicatePatch(String pack, String patch) {
        Patch original = store().find(pack, patch);
        if (original == null) {
            return;
        }
        String name = Patch.unique(Patch.cleanName(patch + " copy"), patches(pack));
        if (write(new Patch(name, pack, original.values()))) {
            list.select(pack, name);
            updateButtons();
        }
    }

    private void deletePatch(String pack, String patch) {
        Patch gone = store().find(pack, patch);
        try {
            if (gone == null || !store().delete(pack, patch)) {
                return;
            }
        } catch (IOException | RuntimeException e) {
            AfterglowMod.LOGGER.error("Could not delete the patch {} of {}", patch, pack, e);
            notify(Component.translatable("afterglow.notice.deleteFailed", patch).withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
            return;
        }
        boolean wasActive = pack.equals(packs.currentPack()) && patch.equals(packs.activePatch());
        if (wasActive) {
            // The options stay as they are; they are just no longer a patch's.
            packs.setActivePatch(null);
        }
        list.select(pack, null);
        patchesChanged();
        if (patches(pack).isEmpty()) {
            expanded.remove(pack);
        }
        notify(Component.translatable("afterglow.notice.deleted", patch).withStyle(ChatFormatting.ITALIC));
        // Set after notify, which forgets the last patch deleted.
        deleted = gone;
        deletedWasActive = wasActive;
        noticeTicks = UNDO_TICKS;
    }

    private void undoDelete() {
        Patch patch = deleted;
        deleted = null;
        noticeTicks = 0;
        if (patch == null || !write(patch)) {
            return;
        }
        if (deletedWasActive && patch.pack().equals(packs.currentPack())) {
            packs.setActivePatch(patch.name());
            refreshPatchState();
        }
        expanded.add(patch.pack());
        list.select(patch.pack(), patch.name());
        updateButtons();
        notify(Component.translatable("afterglow.notice.restored", patch.name()).withStyle(ChatFormatting.ITALIC));
    }

    private void copyPatch(String pack, String patch) {
        Patch found = store().find(pack, patch);
        if (found != null) {
            minecraft.keyboardHandler.setClipboard(found.text());
            notify(Component.translatable("afterglow.notice.copied", patch).withStyle(ChatFormatting.ITALIC));
        }
    }

    /** The patch on the clipboard, or null. */
    private Patch clipboardPatch() {
        try {
            return Patch.parse(minecraft.keyboardHandler.getClipboard());
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Adds the patch on the clipboard: to the pack it was made for when that pack is here, otherwise to the pack
     * selected. A name already taken gets a number.
     */
    private void pastePatch(String selectedPack) {
        Patch patch = clipboardPatch();
        if (patch == null) {
            notify(Component.translatable("afterglow.notice.noPatchOnClipboard").withStyle(ChatFormatting.ITALIC, ChatFormatting.YELLOW));
            return;
        }
        String pack = packs.availablePacks().contains(patch.pack()) ? patch.pack() : selectedPack;
        String name = Patch.unique(patch.name(), patches(pack));
        if (write(new Patch(name, pack, patch.values()))) {
            expanded.add(pack);
            list.select(pack, name);
            updateButtons();
            String title = list.selectedPack() != null ? list.selectedPack().shownName : pack;
            notify(Component.translatable("afterglow.notice.addedPatch", name, title).withStyle(ChatFormatting.ITALIC));
        }
    }

    private void openPatchesFolder(String pack) {
        Path folder = store().folder(pack);
        try {
            Files.createDirectories(folder);
        } catch (IOException e) {
            AfterglowMod.LOGGER.warn("Could not create {}", folder, e);
        }
        Blaze3D.openPath(folder);
    }

    @Override
    public void openMenu(String pack, String patch, int x, int y) {
        boolean current = pack.equals(packs.currentPack());
        boolean missing = list.selectedMissing();
        List<PopupMenu.Item> items = new ArrayList<>();
        items.add(PopupMenu.Item.of(I18n.get("afterglow.screen.apply"), !missing, () -> apply(true)));
        items.add(PopupMenu.Item.of(I18n.get("afterglow.screen.packSettings"), !missing, this::openSettings));
        items.add(null);
        if (patch != null) {
            items.add(PopupMenu.Item.of(I18n.get("afterglow.menu.rename"), true, () -> renamePatch(pack, patch)));
            items.add(PopupMenu.Item.of(I18n.get("afterglow.menu.duplicate"), true, () -> duplicatePatch(pack, patch)));
            items.add(PopupMenu.Item.of(I18n.get("afterglow.menu.update"), current, () -> updatePatch(pack, patch)));
            items.add(PopupMenu.Item.of(I18n.get("afterglow.menu.copy"), true, () -> copyPatch(pack, patch)));
            items.add(null);
            items.add(new PopupMenu.Item(I18n.get("afterglow.menu.delete"), true, true, () -> deletePatch(pack, patch)));
        } else {
            items.add(PopupMenu.Item.of(I18n.get("afterglow.menu.saveAsPatch"), current && !missing, () -> saveCurrentAsPatch(pack)));
            items.add(PopupMenu.Item.of(I18n.get("afterglow.menu.paste"), !missing && clipboardPatch() != null, () -> pastePatch(pack)));
            items.add(PopupMenu.Item.of(I18n.get("afterglow.menu.openPatches"), !missing, () -> openPatchesFolder(pack)));
        }
        menu = new PopupMenu(font, items, x, y, width, height);
    }

    /** What the preview says of a patch: what it changes in its pack. Read once a pack, then kept. */
    private PackPreview.PatchView patchView(String pack, String patch) {
        if (pack == null || patch == null) {
            return null;
        }
        return patchViews.computeIfAbsent(pack + "\u0000" + patch, key -> {
            Patch found = store().find(pack, patch);
            PackManager.OptionCatalog catalog = catalogs.computeIfAbsent(pack, packs::catalog);
            List<String> lines = new ArrayList<>();
            int missing = 0;
            if (found != null && catalog != null) {
                Patch.Comparison comparison = Patch.compare(found.values(), catalog.options());
                Map<String, dev.afterglow.core.PackOptions.Option> byName = new HashMap<>();
                catalog.options().forEach(option -> byName.put(option.name(), option));
                for (Patch.Change change : comparison.changes()) {
                    dev.afterglow.core.PackOptions.Option option = byName.get(change.option());
                    lines.add(catalog.labels().option(change.option()) + ": " + valueText(catalog, option, change.from())
                        + " → " + valueText(catalog, option, change.to()));
                }
                missing = comparison.missing().size();
            }
            int count = found == null ? 0 : catalog == null ? found.values().size() : lines.size();
            return new PackPreview.PatchView(patch, count, lines, missing, catalog == null);
        });
    }

    private static String valueText(PackManager.OptionCatalog catalog, dev.afterglow.core.PackOptions.Option option, String value) {
        return option.toggle() ? (value.equals("true") ? I18n.get("options.on") : I18n.get("options.off")) : catalog.labels().value(option.name(), value);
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

    /** Done and Escape apply what was chosen, as on Iris; Cancel does not. */
    @Override
    public void onClose() {
        apply(false);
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
        list.close();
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
            notify((paths.size() == 1 ? Component.translatable("afterglow.notice.notAPack", paths.getFirst().getFileName().toString())
                : Component.translatable("afterglow.notice.noPacks")).withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
            return;
        }
        Path folder = packs.shaderpacksFolder();
        for (Path pack : dropped) {
            String name = pack.getFileName().toString();
            try {
                Files.createDirectories(folder);
                copy(pack, folder.resolve(name));
            } catch (FileAlreadyExistsException e) {
                notify(Component.translatable("afterglow.notice.alreadyThere", name).withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
                refresh();
                return;
            } catch (IOException | RuntimeException e) {
                AfterglowMod.LOGGER.warn("Could not copy {} into {}", pack, folder, e);
                notify(Component.translatable("afterglow.notice.addFailed", name).withStyle(ChatFormatting.ITALIC, ChatFormatting.RED));
                refresh();
                return;
            }
        }
        watchFolder();
        refresh();
        String first = dropped.getFirst().getFileName().toString();
        if (dropped.size() == 1) {
            list.select(first, null);
            updateButtons();
            notify(Component.translatable("afterglow.notice.added", first).withStyle(ChatFormatting.ITALIC, ChatFormatting.YELLOW));
        } else {
            notify(Component.translatable("afterglow.notice.addedPacks", dropped.size()).withStyle(ChatFormatting.ITALIC, ChatFormatting.YELLOW));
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
