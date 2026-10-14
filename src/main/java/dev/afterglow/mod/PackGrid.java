package dev.afterglow.mod;

import com.mojang.blaze3d.platform.NativeImage;
import dev.afterglow.core.PackDetails;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * The shader packs as a grid of cards, each with a band of colour from its name (and the pack's own pack.png on
 * it when it has one), its name, and whether it is a zip or a folder and how large. The last card adds packs.
 */
final class PackGrid extends AbstractScrollArea {
    /** What the grid asks of the screen it is on. */
    interface Host {
        boolean shadersOn();

        /** The pack in use, as last applied. */
        String applied();

        /** A pack was picked with the pointer or the keys; apply is true for a double click or Enter. */
        void picked(String name, boolean apply);

        void addPacks();
    }

    static final int ACCENT = 0xFFFFB84D;
    private static final int MISSING_COLOUR = 0xFFFF6B6B;
    private static final int MIN_CARD_WIDTH = 118;
    private static final int MAX_WIDTH = 620;
    private static final int CARD_HEIGHT = 66;
    private static final int BAND_HEIGHT = 26;
    private static final int THUMBNAIL_SIZE = 20;
    private static final int GAP = 6;
    private static final int PAD = 4;
    private static final int SCROLLBAR = 4;

    private final Minecraft minecraft;
    private final Font font;
    private final Host host;
    private final Path folder;
    private final List<Card> cards = new ArrayList<>();
    /** What is known of each pack by name, kept while the screen is open so a refresh reads nothing twice. */
    private final Map<String, Card> known = new HashMap<>();
    private final List<Identifier> textures = new ArrayList<>();
    private int selected = -1;
    private int columns = 1;
    private int cardWidth = MIN_CARD_WIDTH;
    private int left;
    private int hovered = -1;

    PackGrid(Minecraft minecraft, Host host, Path folder) {
        super(0, 0, 0, 0, Component.literal("Shader packs"), defaultSettings(CARD_HEIGHT / 2));
        this.minecraft = minecraft;
        this.font = minecraft.font;
        this.host = host;
        this.folder = folder;
    }

    void place(int x, int y, int width, int height) {
        setRectangle(width, height, x, y);
        layout();
        refreshScrollAmount();
    }

    private void layout() {
        int inner = Math.min(MAX_WIDTH, width - 2 * PAD - SCROLLBAR - 4);
        columns = Math.max(1, Math.min(4, (inner + GAP) / (MIN_CARD_WIDTH + GAP)));
        cardWidth = (inner - (columns - 1) * GAP) / columns;
        int used = columns * cardWidth + (columns - 1) * GAP;
        left = getX() + (width - used) / 2;
    }

    /** Builds the cards from the packs in the folder, and the one in use when it is no longer there. */
    void setPacks(List<String> names, String applied) {
        String keep = selectedName();
        if (keep == null) {
            keep = applied;
        }
        cards.clear();
        for (String name : names) {
            Card card = known.get(name);
            if (card == null || card.missing) {
                card = read(name);
                known.put(name, card);
            }
            cards.add(card);
        }
        if (!applied.isEmpty() && !names.contains(applied)) {
            cards.add(new Card(this, applied, true, "", -1, null, 0, 0));
        }
        selected = -1;
        select(keep);
        refreshScrollAmount();
    }

    /** Reads the pack again: the watcher said it changed. */
    void forget() {
        known.clear();
        releaseTextures();
    }

    String selectedName() {
        return selected >= 0 && selected < cards.size() ? cards.get(selected).name : null;
    }

    boolean selectedMissing() {
        return selected >= 0 && selected < cards.size() && cards.get(selected).missing;
    }

    boolean isEmpty() {
        return cards.isEmpty();
    }

    void select(String name) {
        for (int i = 0; i < cards.size(); i++) {
            if (cards.get(i).name.equals(name)) {
                selected = i;
                scrollTo(i);
                return;
            }
        }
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

    private Card read(String name) {
        Path pack = folder.resolve(name);
        String kind = java.nio.file.Files.isDirectory(pack) ? "Folder" : "ZIP";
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
        return new Card(this, name, false, kind, size, thumbnail, thumbWidth, thumbHeight);
    }

    private int count() {
        return cards.size() + 1;
    }

    private int rows() {
        return (count() + columns - 1) / columns;
    }

    @Override
    protected int contentHeight() {
        return rows() * (CARD_HEIGHT + GAP) - GAP + 2 * PAD;
    }

    @Override
    protected double scrollRate() {
        return (CARD_HEIGHT + GAP) / 2.0;
    }

    @Override
    protected int scrollBarX() {
        return getRight() - SCROLLBAR - 1;
    }

    @Override
    public int scrollbarWidth() {
        return SCROLLBAR;
    }

    private int cardX(int index) {
        return left + index % columns * (cardWidth + GAP);
    }

    private int cardY(int index) {
        return getY() + PAD + index / columns * (CARD_HEIGHT + GAP) - (int) scrollAmount();
    }

    private void scrollTo(int index) {
        int top = PAD + index / columns * (CARD_HEIGHT + GAP);
        if (top - PAD < scrollAmount()) {
            setScrollAmount(top - PAD);
        } else if (top + CARD_HEIGHT + PAD > scrollAmount() + height) {
            setScrollAmount(top + CARD_HEIGHT + PAD - height);
        }
    }

    private int cardAt(double mouseX, double mouseY) {
        if (!isMouseOver(mouseX, mouseY)) {
            return -1;
        }
        for (int i = 0; i < count(); i++) {
            int x = cardX(i);
            int y = cardY(i);
            if (mouseX >= x && mouseX < x + cardWidth && mouseY >= y && mouseY < y + CARD_HEIGHT) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        hovered = cardAt(mouseX, mouseY);
        boolean on = host.shadersOn();
        String applied = host.applied();
        graphics.enableScissor(getX(), getY(), getRight(), getBottom());
        for (int i = 0; i < count(); i++) {
            int y = cardY(i);
            if (y + CARD_HEIGHT < getY() || y > getBottom()) {
                continue;
            }
            if (i < cards.size()) {
                cards.get(i).draw(graphics, cardX(i), y, i == selected, i == hovered, on, on && cards.get(i).name.equals(applied),
                    mouseX, mouseY);
            } else {
                drawAddCard(graphics, cardX(i), y, i == hovered);
            }
        }
        graphics.disableScissor();
        if (scrollable()) {
            int x = scrollBarX();
            graphics.fill(x, getY(), x + SCROLLBAR, getBottom(), 0x40000000);
            int barY = scrollBarY();
            graphics.fill(x, barY, x + SCROLLBAR, barY + scrollerHeight(), isOverScrollbar(mouseX, mouseY) ? 0xFFFFFFFF : 0xFFA0A0A0);
        }
    }

    private void drawAddCard(GuiGraphicsExtractor graphics, int x, int y, boolean hovered) {
        int colour = hovered ? 0xFFFFFFFF : 0xFF707070;
        if (hovered) {
            graphics.fill(x, y, x + cardWidth, y + CARD_HEIGHT, 0x40FFFFFF);
        }
        dashed(graphics, x, y, cardWidth, CARD_HEIGHT, colour);
        int middle = x + cardWidth / 2;
        graphics.centeredText(font, Component.literal("+").withStyle(ChatFormatting.BOLD), middle, y + 14, colour);
        graphics.centeredText(font, Component.literal("Add shader packs"), middle, y + 29, hovered ? 0xFFFFFFFF : 0xFFD0D0D0);
        graphics.centeredText(font, Component.literal("Drop here or click"), middle, y + 41, 0xFF8A8A8A);
    }

    private static void dashed(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int colour) {
        for (int i = 0; i < width; i += 6) {
            int end = Math.min(x + i + 3, x + width);
            graphics.fill(x + i, y, end, y + 1, colour);
            graphics.fill(x + i, y + height - 1, end, y + height, colour);
        }
        for (int i = 0; i < height; i += 6) {
            int end = Math.min(y + i + 3, y + height);
            graphics.fill(x, y + i, x + 1, end, colour);
            graphics.fill(x + width - 1, y + i, x + width, end, colour);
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
        int index = cardAt(event.x(), event.y());
        if (index < 0) {
            return false;
        }
        playDownSound(minecraft.getSoundManager());
        if (index == cards.size()) {
            host.addPacks();
        } else {
            selected = index;
            host.picked(cards.get(index).name, doubleClick);
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (cards.isEmpty()) {
            return false;
        }
        if (event.isConfirmation() && selected >= 0) {
            host.picked(cards.get(selected).name, true);
            return true;
        }
        int step = switch (event.key()) {
            case 262 -> 1;
            case 263 -> -1;
            case 264 -> columns;
            case 265 -> -columns;
            default -> 0;
        };
        if (step == 0) {
            return false;
        }
        int next = selected < 0 ? 0 : selected + step;
        if (next < 0 || next >= cards.size()) {
            // Down from the last row lands on the last card; anything else off the grid stays put.
            if (step == columns && selected / columns < (cards.size() - 1) / columns) {
                next = cards.size() - 1;
            } else {
                return true;
            }
        }
        selected = next;
        scrollTo(next);
        host.picked(cards.get(next).name, false);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        String name = selectedName();
        output.add(NarratedElementType.TITLE, name == null ? getMessage() : Component.translatable("narrator.select", name));
    }

    /** A pack as the grid shows it. */
    private static final class Card {
        private final PackGrid grid;
        final String name;
        final boolean missing;
        private final String shownName;
        private final String meta;
        private final int[] gradient;
        private final Identifier thumbnail;
        private final int thumbWidth;
        private final int thumbHeight;

        Card(PackGrid grid, String name, boolean missing, String kind, long size, Identifier thumbnail, int thumbWidth, int thumbHeight) {
            this.grid = grid;
            this.name = name;
            this.missing = missing;
            this.shownName = name.toLowerCase(Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
            String sizeLabel = PackDetails.sizeLabel(size);
            this.meta = missing ? "" : sizeLabel.isEmpty() ? kind : kind + "  ·  " + sizeLabel;
            this.gradient = PackDetails.gradient(name);
            this.thumbnail = thumbnail;
            this.thumbWidth = thumbWidth;
            this.thumbHeight = thumbHeight;
        }

        void draw(GuiGraphicsExtractor graphics, int x, int y, boolean selected, boolean hovered, boolean on, boolean inUse,
                int mouseX, int mouseY) {
            Font font = grid.font;
            int width = grid.cardWidth;
            int fill = selected ? 0xC0303030 : hovered ? 0xB0262626 : 0x90000000;
            graphics.fill(x, y, x + width, y + CARD_HEIGHT, fill);
            // The band: the name's two colours from left to right, darker towards its foot.
            for (int i = 0; i < width; i += 2) {
                graphics.fill(x + i, y, Math.min(x + i + 2, x + width), y + BAND_HEIGHT, mix(gradient[0], gradient[1], i / (float) width));
            }
            graphics.fillGradient(x, y + BAND_HEIGHT - 10, x + width, y + BAND_HEIGHT, 0x00000000, 0x50000000);
            if (thumbnail != null) {
                int tx = x + 4;
                int ty = y + (BAND_HEIGHT - THUMBNAIL_SIZE) / 2;
                graphics.fill(tx - 1, ty - 1, tx + THUMBNAIL_SIZE + 1, ty + THUMBNAIL_SIZE + 1, 0xC0000000);
                // The middle square of the picture, whatever its shape.
                int side = Math.min(thumbWidth, thumbHeight);
                graphics.blit(RenderPipelines.GUI_TEXTURED, thumbnail, tx, ty, (thumbWidth - side) / 2f, (thumbHeight - side) / 2f,
                    THUMBNAIL_SIZE, THUMBNAIL_SIZE, side, side, thumbWidth, thumbHeight);
            }
            if (!on || missing) {
                graphics.fill(x, y, x + width, y + BAND_HEIGHT, 0xA0000000);
            }
            if (inUse) {
                badge(graphics, font, "IN USE", x + width, y, ACCENT);
            } else if (missing) {
                badge(graphics, font, "MISSING", x + width, y, MISSING_COLOUR);
            }
            int textColour = !on && !hovered && !selected ? 0xFFA2A2A2 : 0xFFFFFFFF;
            List<FormattedCharSequence> lines = font.split(Component.literal(shownName), width - 10);
            boolean cut = lines.size() > 2;
            if (cut) {
                String second = font.plainSubstrByWidth(shownName.substring(font.plainSubstrByWidth(shownName, width - 10).length()),
                    width - 22);
                lines = List.of(lines.get(0), Component.literal(second + "...").getVisualOrderText());
            }
            int textY = y + BAND_HEIGHT + 5;
            for (FormattedCharSequence line : lines) {
                graphics.text(font, line, x + 5, textY, textColour);
                textY += 10;
            }
            if (!meta.isEmpty()) {
                graphics.text(font, meta, x + 5, y + CARD_HEIGHT - 12, 0xFF8A8A8A);
            }
            int border = selected ? 0xFFFFFFFF : inUse ? 0xC0FFB84D : hovered ? 0xFFA0A0A0 : 0xFF404040;
            graphics.outline(x, y, width, CARD_HEIGHT, border);
            if (cut && hovered) {
                graphics.setTooltipForNextFrame(font, Component.literal(name), mouseX, mouseY);
            }
        }

        private static void badge(GuiGraphicsExtractor graphics, Font font, String text, int right, int top, int colour) {
            int width = font.width(text) + 8;
            int x = right - width - 4;
            int y = top + 4;
            graphics.fill(x, y, x + width, y + 12, 0xD0000000);
            graphics.outline(x, y, width, 12, colour & 0x80FFFFFF);
            graphics.text(font, text, x + 4, y + 2, colour);
        }

        private static int mix(int a, int b, float t) {
            int r = Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
            int g = Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
            int bl = Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
            return 0xFF000000 | r << 16 | g << 8 | bl;
        }
    }
}
