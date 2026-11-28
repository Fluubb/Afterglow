package dev.afterglow.mod;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.afterglow.core.PackDetails;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The shader packs as a list of names, each pack's patches folding out beneath it: a bar of light slides to the
 * row selected, the pack or patch in use is marked, and the last line adds packs. The rows come in one after
 * another when the screen opens, and patches slide open and shut.
 */
final class PackList extends AbstractScrollArea {
    /** What the list asks of the screen it is on. */
    interface Host {
        boolean shadersOn();

        /** The pack in use, as last applied. */
        String applied();

        /** Whether the pack in use is not running, or not all of it. */
        boolean appliedHasProblem();

        /** The patch the pack in use runs, or null. */
        String activePatch();

        /** Whether the options in use have changed since the active patch was applied or saved. */
        boolean patchModified();

        /** The names of a pack's patches, in order. */
        List<String> patches(String pack);

        /** The packs whose patches are shown; kept by the screen, so they stay open while it is. */
        Set<String> expanded();

        /** A row was picked with the pointer or the keys; patch is null for the pack itself. */
        void picked(String pack, String patch, boolean apply);

        /** Asks for the menu of a row, at a point on the screen. */
        void openMenu(String pack, String patch, int x, int y);

        void addPacks();

        /** When the screen first opened, for the rows coming in. */
        long openedAt();
    }

    static final int ACCENT = 0xFFFFB84D;
    static final int PROBLEM = 0xFFFF6B6B;
    private static final int ROW = 20;
    private static final int PAD = 2;
    private static final int SCROLLBAR = 2;
    /** Where a pack's name starts, after the space for its arrow; a patch's is further in. */
    private static final int PACK_INDENT = 14;
    private static final int PATCH_INDENT = 24;
    private static final int MENU_ZONE = 18;

    private final Minecraft minecraft;
    private final Font font;
    private final Host host;
    private final Path folder;
    private final List<Pack> packs = new ArrayList<>();
    /** What is known of each pack by name, kept while the screen is open so a refresh reads nothing twice. */
    private final Map<String, Pack> known = new HashMap<>();
    private final Map<String, List<String>> patches = new HashMap<>();
    private final List<Identifier> textures = new ArrayList<>();
    private final Map<String, Motion> hover = new HashMap<>();
    /** How far open each patch row is, from 0 to 1. */
    private final Map<String, Motion> reveal = new HashMap<>();
    /** Where the selection bar is, in pixels from the top of the list's contents, and how bright. */
    private final Motion barY = new Motion(0, 18);
    private final Motion barShown = new Motion(0, 14);
    private final Motion on = new Motion(1, 10);
    private String selectedPack;
    private String selectedPatch;
    private boolean drawn;
    /** The rows as laid out in the last frame, for the pointer and the keys. */
    private List<Placed> layout = List.of();

    /** A row: a pack, one of its patches, or the line that adds packs (pack null). */
    private record Row(Pack pack, String patch) {
        String key() {
            return pack == null ? "" : patch == null ? pack.name : pack.name + "\u0000" + patch;
        }
    }

    /** A row where it is drawn: top in the list's contents, and how much of a row's height it has. */
    private record Placed(Row row, float top, float open) {}

    PackList(Minecraft minecraft, Host host, Path folder) {
        super(0, 0, 0, 0, Component.translatable("afterglow.list.title"), defaultSettings(ROW));
        this.minecraft = minecraft;
        this.font = minecraft.font;
        this.host = host;
        this.folder = folder;
        on.snap(host.shadersOn() ? 1 : 0);
    }

    void place(int x, int y, int width, int height) {
        setRectangle(width, height, x, y);
        refreshScrollAmount();
    }

    /** Builds the rows from the packs in the folder, and the one in use when it is no longer there. */
    void setPacks(List<String> names, String applied) {
        packs.clear();
        for (String name : names) {
            Pack pack = known.get(name);
            if (pack == null || pack.missing) {
                pack = read(name);
                known.put(name, pack);
            }
            packs.add(pack);
        }
        // In the order of the names shown, so a pack that gives its own title sits where a player looks for it.
        packs.sort(java.util.Comparator.comparing((Pack pack) -> pack.shownName, String.CASE_INSENSITIVE_ORDER));
        // The built-in pack first; the sort is stable, so the others keep their order.
        packs.sort(java.util.Comparator.comparing((Pack pack) -> !dev.afterglow.core.BuiltinPack.isBuiltin(pack.name)));
        if (!applied.isEmpty() && !names.contains(applied)) {
            packs.add(new Pack(applied, true, "", -1, null, 0, 0));
        }
        refreshPatches();
        if (selectedPack == null || pack(selectedPack) == null) {
            select(applied, null);
        } else {
            select(selectedPack, selectedPatch);
        }
        refreshScrollAmount();
    }

    /** Reads every pack's patches again: one was saved, renamed or deleted. */
    void refreshPatches() {
        patches.clear();
        for (Pack pack : packs) {
            if (!pack.missing) {
                patches.put(pack.name, host.patches(pack.name));
            }
        }
        if (selectedPatch != null && !patchesOf(selectedPack).contains(selectedPatch)) {
            selectedPatch = null;
        }
    }

    private List<String> patchesOf(String pack) {
        return patches.getOrDefault(pack, List.of());
    }

    /** Reads the packs again: the watcher said something changed. */
    void forget() {
        known.clear();
        releaseTextures();
    }

    private Pack pack(String name) {
        for (Pack pack : packs) {
            if (pack.name.equals(name)) {
                return pack;
            }
        }
        return null;
    }

    Pack selectedPack() {
        return selectedPack == null ? null : pack(selectedPack);
    }

    String selectedName() {
        Pack pack = selectedPack();
        return pack != null ? pack.name : null;
    }

    /** The patch selected, or null when a pack itself is. */
    String selectedPatch() {
        return selectedPack() != null ? selectedPatch : null;
    }

    boolean selectedMissing() {
        Pack pack = selectedPack();
        return pack != null && pack.missing;
    }

    boolean isEmpty() {
        return packs.isEmpty();
    }

    /** Selects a pack, or one of its patches, opening the pack to show it. */
    void select(String name, String patch) {
        if (pack(name) == null) {
            return;
        }
        selectedPack = name;
        selectedPatch = patch != null && patchesOf(name).contains(patch) ? patch : null;
        if (selectedPatch != null) {
            host.expanded().add(name);
        }
        barShown.set(1);
        scrollToSelected();
    }

    void setExpanded(String pack, boolean open) {
        if (open && !patchesOf(pack).isEmpty()) {
            host.expanded().add(pack);
        } else {
            host.expanded().remove(pack);
            if (pack.equals(selectedPack) && selectedPatch != null) {
                // The selection follows its patch back into the pack.
                selectedPatch = null;
            }
        }
    }

    private boolean expanded(String pack) {
        return host.expanded().contains(pack) && !patchesOf(pack).isEmpty();
    }

    /** Lets go of the thumbnails: the screen is closing. */
    void close() {
        releaseTextures();
        known.clear();
    }

    private void releaseTextures() {
        for (Identifier id : textures) {
            minecraft.getTextureManager().release(id);
        }
        textures.clear();
    }

    private Pack read(String name) {
        boolean builtin = dev.afterglow.core.BuiltinPack.isBuiltin(name);
        Path pack = builtin ? BuiltinPackFiles.root() : folder.resolve(name);
        if (pack == null) {
            return new Pack(name, true, "", -1, null, 0, 0);
        }
        String kind = builtin ? I18n.get("afterglow.list.builtin") : java.nio.file.Files.isDirectory(pack) ? I18n.get("afterglow.list.folder") : "ZIP";
        long size = PackDetails.size(pack);
        Identifier thumbnail = null;
        int thumbWidth = 0;
        int thumbHeight = 0;
        byte[] png = PackDetails.thumbnail(pack);
        if (png != null) {
            try {
                NativeImage image = NativeImage.read(png);
                thumbWidth = image.getWidth();
                thumbHeight = image.getHeight();
                thumbnail = Identifier.fromNamespaceAndPath("afterglow", "pack_thumbnail/" + Integer.toHexString(name.hashCode())
                    + "_" + textures.size());
                minecraft.getTextureManager().register(thumbnail, new DynamicTexture(() -> "Afterglow pack thumbnail " + name, image));
                textures.add(thumbnail);
            } catch (java.io.IOException | RuntimeException e) {
                AfterglowMod.LOGGER.warn("Could not read the pack.png of {}", name, e);
                thumbnail = null;
            }
        }
        return new Pack(name, false, kind, size, thumbnail, thumbWidth, thumbHeight, PackDetails.info(pack));
    }

    /**
     * Lays the rows out: each pack, its patches as far open as they are, then the line that adds packs. A patch
     * row that has finished closing is left out.
     */
    private List<Placed> lay() {
        List<Placed> placed = new ArrayList<>();
        float top = PAD;
        for (Pack pack : packs) {
            placed.add(new Placed(new Row(pack, null), top, 1));
            top += ROW;
            boolean open = expanded(pack.name);
            for (String patch : patchesOf(pack.name)) {
                Row row = new Row(pack, patch);
                Motion motion = reveal.computeIfAbsent(row.key(), key -> new Motion(0, 16));
                motion.set(open);
                if (!drawn) {
                    // Open from the start rather than sliding open as the screen comes in.
                    motion.snap(open ? 1 : 0);
                }
                float amount = motion.get();
                if (amount > 0.001f) {
                    placed.add(new Placed(row, top, amount));
                    top += ROW * amount;
                }
            }
        }
        placed.add(new Placed(new Row(null, null), top, 1));
        return placed;
    }

    private float contentTotal() {
        Placed last = layout.isEmpty() ? null : layout.getLast();
        return last == null ? 2 * PAD + ROW : last.top() + ROW + PAD;
    }

    @Override
    protected int contentHeight() {
        return Math.round(contentTotal());
    }

    @Override
    protected double scrollRate() {
        return ROW;
    }

    @Override
    protected int scrollBarX() {
        return getRight() - SCROLLBAR;
    }

    @Override
    public int scrollbarWidth() {
        return SCROLLBAR;
    }

    private int screenY(float top) {
        return Math.round(getY() + top - (float) scrollAmount());
    }

    /** Where the selected row will be once everything has finished moving, in the list's contents. */
    private float selectedTop() {
        float top = PAD;
        for (Pack pack : packs) {
            if (pack.name.equals(selectedPack) && selectedPatch == null) {
                return top;
            }
            top += ROW;
            if (expanded(pack.name)) {
                for (String patch : patchesOf(pack.name)) {
                    if (pack.name.equals(selectedPack) && patch.equals(selectedPatch)) {
                        return top;
                    }
                    top += ROW;
                }
            }
        }
        return -1;
    }

    private void scrollToSelected() {
        float top = selectedTop();
        if (top < 0 || height <= 0) {
            return;
        }
        if (top - PAD < scrollAmount()) {
            setScrollAmount(top - PAD);
        } else if (top + ROW + PAD > scrollAmount() + height) {
            setScrollAmount(top + ROW + PAD - height);
        }
    }

    private Placed placedAt(double mouseX, double mouseY) {
        if (!isMouseOver(mouseX, mouseY) || mouseX >= scrollBarX() - 2 && scrollable()) {
            return null;
        }
        double top = mouseY - getY() + scrollAmount();
        for (Placed placed : layout) {
            if (top >= placed.top() && top < placed.top() + ROW * placed.open()) {
                return placed;
            }
        }
        return null;
    }

    private boolean isSelected(Row row) {
        return row.pack() != null && row.pack().name.equals(selectedPack)
            && (row.patch() == null ? selectedPatch == null : row.patch().equals(selectedPatch));
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        layout = lay();
        Placed hovered = placedAt(mouseX, mouseY);
        on.set(host.shadersOn());
        float lit = on.get();
        int right = getRight() - (scrollable() ? SCROLLBAR + 3 : 0);
        graphics.enableScissor(getX(), getY(), getRight(), getBottom());

        // The selection: a soft band that slides from row to row, with a bar of the accent at its left.
        float target = selectedTop();
        if (target >= 0) {
            barY.set(target);
            if (!drawn) {
                // The bar starts on the pack in use rather than sliding down to it from the top.
                barY.snap(target);
            }
        } else {
            barShown.set(0);
        }
        float shown = barShown.get();
        if (shown > 0) {
            int y = screenY(barY.get());
            graphics.fill(getX(), y, right, y + ROW, Motion.fade(0x1EFFFFFF, shown));
            graphics.fill(getX(), y + 3, getX() + 2, y + ROW - 3, Motion.fade(Motion.mix(0xFF8A8A8A, ACCENT, lit), shown));
        }

        long opened = host.openedAt();
        int index = 0;
        boolean afterBuiltin = false;
        for (Placed placed : layout) {
            int y = screenY(placed.top());
            int rowHeight = Math.round(ROW * placed.open());
            boolean builtin = placed.row().pack() != null && dev.afterglow.core.BuiltinPack.isBuiltin(placed.row().pack().name);
            boolean firstAfterBuiltin = afterBuiltin && !builtin;
            afterBuiltin = builtin;
            if (y + rowHeight < getY() || y > getBottom()) {
                index++;
                continue;
            }
            // Each row comes in a moment after the one above, sliding in from the left.
            float in = Motion.easeOut(opened, 60 + Math.min(index++, 12) * 28L, 260) * placed.open();
            if (in <= 0.01f) {
                continue;
            }
            Row row = placed.row();
            Motion h = hover.computeIfAbsent(row.key(), k -> new Motion(0, 16));
            h.set(hovered != null && hovered.row().equals(row));
            float hv = h.get();
            graphics.enableScissor(getX(), Math.max(getY(), y), getRight(), Math.min(getBottom(), y + rowHeight));
            if (hv > 0) {
                graphics.fill(getX(), y, right, y + ROW, Motion.fade(0x12FFFFFF, hv * in));
            }
            if (builtin && row.patch() == null) {
                // The pack that comes with Afterglow: outlined in the accent colour, a little brighter under the pointer,
                // so it stands out from the packs in the folder.
                graphics.outline(getX() + 4, y + 1, right - getX() - 5, ROW - 2,
                    Motion.fade(Motion.mix(0x70FFB84D, 0xD0FFB84D, hv), in));
            }
            if (firstAfterBuiltin) {
                // A faint line between it (and its patches) and the packs from the folder.
                graphics.fill(getX() + 6, y, right - 6, y + 1, Motion.fade(0x28FFFFFF, in));
            }
            int slide = Math.round((1 - in) * -10) + Math.round(hv * 2);
            if (row.pack() == null) {
                int colour = Motion.mix(0xFF8A8A8A, 0xFFFFFFFF, hv);
                graphics.text(font, "+  Add packs...", getX() + PACK_INDENT + slide, y + 6, Motion.fade(colour, in));
            } else if (row.patch() == null) {
                drawPack(graphics, row, getX() + PACK_INDENT + slide, y, right, hv, lit, in, mouseX, mouseY);
            } else {
                drawPatch(graphics, row, getX() + PATCH_INDENT + slide, y, right, hv, lit, in, mouseX, mouseY);
            }
            graphics.disableScissor();
        }
        graphics.disableScissor();
        drawn = true;

        if (scrollable()) {
            int x = scrollBarX();
            int barTop = scrollBarY();
            graphics.fill(x, barTop, x + SCROLLBAR, barTop + scrollerHeight(), isOverScrollbar(mouseX, mouseY) ? 0xC0FFFFFF : 0x50FFFFFF);
        }
    }

    private int nameColour(boolean selected, float hover, float lit) {
        int dim = Motion.mix(0xFF7A7A7A, 0xFFBDBDBD, lit);
        return selected ? 0xFFFFFFFF : Motion.mix(dim, 0xFFFFFFFF, hover);
    }

    /** The text cut to fit room, with "..." when it is cut. */
    private String fit(String text, int room) {
        return font.width(text) <= room ? text : font.plainSubstrByWidth(text, room - font.width("...")) + "...";
    }

    private void drawPack(GuiGraphicsExtractor graphics, Row row, int x, int y, int right, float hover, float lit, float in,
            int mouseX, int mouseY) {
        Pack pack = row.pack();
        boolean inUse = pack.name.equals(host.applied()) && host.shadersOn();
        boolean open = expanded(pack.name);
        // The pack in use is marked here unless its patch in use is showing beneath it.
        boolean marked = pack.missing || inUse && (host.activePatch() == null || !open);
        if (!patchesOf(pack.name).isEmpty()) {
            arrow(graphics, getX() + 5, y + 7, open, Motion.fade(Motion.mix(0xFF6A6A6A, 0xFFFFFFFF, hover), in));
        }
        int room = right - x - (marked ? 14 : 6);
        String name = fit(pack.shownName, room);
        int colour = nameColour(isSelected(row), hover, lit);
        if (pack.missing) {
            colour = Motion.mix(colour, PROBLEM, 0.5f);
        }
        graphics.text(font, name, x, y + 6, Motion.fade(colour, in));
        if (marked) {
            dot(graphics, right - 9, y + 8, pack.missing || host.appliedHasProblem() ? PROBLEM : ACCENT, false, in);
        }
        if (!name.equals(pack.shownName) && mouseY >= y && mouseY < y + ROW && mouseX >= x && mouseX < right && isMouseOver(mouseX, mouseY)) {
            graphics.setTooltipForNextFrame(font, Component.literal(pack.shownName), mouseX, mouseY);
        }
    }

    private void drawPatch(GuiGraphicsExtractor graphics, Row row, int x, int y, int right, float hover, float lit, float in,
            int mouseX, int mouseY) {
        Pack pack = row.pack();
        boolean selected = isSelected(row);
        // The line that ties the patch to its pack.
        graphics.fill(getX() + 7, y, getX() + 8, y + ROW, Motion.fade(0x30FFFFFF, in));
        graphics.fill(getX() + 8, y + 10, getX() + 13, y + 11, Motion.fade(0x30FFFFFF, in));
        boolean inUse = pack.name.equals(host.applied()) && host.shadersOn() && row.patch().equals(host.activePatch());
        boolean showMenu = hover > 0.01f || selected;
        int room = right - x - (showMenu ? MENU_ZONE + 4 : inUse ? 14 : 6);
        String name = fit(row.patch(), room);
        int colour = Motion.mix(nameColour(selected, hover, lit), 0xFF000000 | ACCENT & 0xFFFFFF, inUse && !selected ? 0.25f : 0);
        graphics.text(font, name, x, y + 6, Motion.fade(colour, in));
        if (showMenu) {
            // A handle for the patch's menu: three dots, brighter under the pointer.
            boolean over = mouseX >= right - MENU_ZONE && mouseX < right && mouseY >= y && mouseY < y + ROW;
            int dots = Motion.fade(over ? 0xFFFFFFFF : 0xFF9A9A9A, in * Math.max(hover, selected ? 1 : 0));
            for (int i = 0; i < 3; i++) {
                graphics.fill(right - 14 + i * 4, y + 9, right - 12 + i * 4, y + 11, dots);
            }
        } else if (inUse) {
            dot(graphics, right - 9, y + 8, host.appliedHasProblem() ? PROBLEM : ACCENT, host.patchModified(), in);
        }
        if (!name.equals(row.patch()) && mouseY >= y && mouseY < y + ROW && mouseX >= x && mouseX < right - MENU_ZONE
                && isMouseOver(mouseX, mouseY)) {
            graphics.setTooltipForNextFrame(font, Component.literal(row.patch()), mouseX, mouseY);
        }
    }

    /** The mark of what is in use: a dot, or a ring when it has been changed since. */
    private static void dot(GuiGraphicsExtractor graphics, int x, int y, int colour, boolean ring, float in) {
        if (ring) {
            graphics.outline(x - 1, y - 1, 6, 6, Motion.fade(colour, in));
        } else {
            graphics.fill(x, y, x + 4, y + 4, Motion.fade(colour, in));
        }
    }

    /** A small triangle: pointing right when the pack is shut, down when open. */
    private static void arrow(GuiGraphicsExtractor graphics, int x, int y, boolean open, int colour) {
        for (int i = 0; i < 3; i++) {
            if (open) {
                graphics.fill(x - 1 + i, y + 1 + i, x + 6 - i, y + 2 + i, colour);
            } else {
                graphics.fill(x + i, y - 1 + i, x + 1 + i, y + 6 - i, colour);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!visible || !isMouseOver(event.x(), event.y())) {
            return false;
        }
        if (updateScrolling(event)) {
            return true;
        }
        Placed placed = placedAt(event.x(), event.y());
        if (placed == null) {
            return false;
        }
        Row row = placed.row();
        playDownSound(minecraft.getSoundManager());
        if (row.pack() == null) {
            if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
                host.addPacks();
            }
            return true;
        }
        int right = getRight() - (scrollable() ? SCROLLBAR + 3 : 0);
        boolean onArrow = row.patch() == null && event.x() < getX() + PACK_INDENT - 1 && !patchesOf(row.pack().name).isEmpty();
        boolean onMenu = row.patch() != null && event.x() >= right - MENU_ZONE;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && onArrow) {
            setExpanded(row.pack().name, !expanded(row.pack().name));
            return true;
        }
        select(row.pack().name, row.patch());
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT || onMenu) {
            host.picked(row.pack().name, row.patch(), false);
            host.openMenu(row.pack().name, row.patch(), (int) event.x(), (int) event.y());
            return true;
        }
        host.picked(row.pack().name, row.patch(), doubleClick);
        return true;
    }

    /** The rows the keys move through: every pack, and the patches of the open ones. */
    private List<Row> keyRows() {
        List<Row> rows = new ArrayList<>();
        for (Pack pack : packs) {
            rows.add(new Row(pack, null));
            if (expanded(pack.name)) {
                for (String patch : patchesOf(pack.name)) {
                    rows.add(new Row(pack, patch));
                }
            }
        }
        return rows;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (packs.isEmpty()) {
            return false;
        }
        Pack pack = selectedPack();
        if (event.isConfirmation() && pack != null) {
            host.picked(pack.name, selectedPatch(), true);
            return true;
        }
        if (pack != null && event.isRight() && selectedPatch == null) {
            setExpanded(pack.name, true);
            return true;
        }
        if (pack != null && event.isLeft()) {
            if (selectedPatch != null) {
                select(pack.name, null);
                host.picked(pack.name, null, false);
            } else {
                setExpanded(pack.name, false);
            }
            return true;
        }
        int step = event.isDown() ? 1 : event.isUp() ? -1 : 0;
        if (step == 0) {
            return false;
        }
        List<Row> rows = keyRows();
        int at = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (isSelected(rows.get(i))) {
                at = i;
            }
        }
        int next = at < 0 ? 0 : Math.clamp(at + step, 0, rows.size() - 1);
        if (next != at) {
            Row row = rows.get(next);
            select(row.pack().name, row.patch());
            host.picked(row.pack().name, row.patch(), false);
        }
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        Pack pack = selectedPack();
        String name = pack == null ? null : selectedPatch != null ? selectedPatch + ", patch of " + pack.shownName : pack.shownName;
        output.add(NarratedElementType.TITLE, name == null ? getMessage() : Component.translatable("narrator.select", name));
    }

    /** A pack as the list and the preview show it. */
    static final class Pack {
        final String name;
        final boolean missing;
        /** The pack's own title when it gives one, otherwise its file name without .zip. */
        final String shownName;
        /** The file name, when the title shown is the pack's own; otherwise null. */
        final String fileName;
        /** Its version and author, as far as it gives them, or null. */
        final String byline;
        final String meta;
        final int[] gradient;
        final Identifier thumbnail;
        final int thumbWidth;
        final int thumbHeight;

        Pack(String name, boolean missing, String kind, long size, Identifier thumbnail, int thumbWidth, int thumbHeight) {
            this(name, missing, kind, size, thumbnail, thumbWidth, thumbHeight, PackDetails.Info.NONE);
        }

        Pack(String name, boolean missing, String kind, long size, Identifier thumbnail, int thumbWidth, int thumbHeight,
                PackDetails.Info info) {
            this.name = name;
            this.missing = missing;
            String bare = name.toLowerCase(Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
            this.shownName = info.title() != null ? info.title() : bare;
            this.fileName = info.title() != null ? name : null;
            String version = info.version();
            String author = info.author() != null ? "by " + info.author() : null;
            this.byline = version != null && author != null ? version + "  ·  " + author : version != null ? version : author;
            String sizeLabel = PackDetails.sizeLabel(size);
            this.meta = missing ? "" : sizeLabel.isEmpty() ? kind : kind + "  ·  " + sizeLabel;
            this.gradient = PackDetails.gradient(name);
            this.thumbnail = thumbnail;
            this.thumbWidth = thumbWidth;
            this.thumbHeight = thumbHeight;
        }
    }
}
