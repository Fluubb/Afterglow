package dev.afterglow.mod;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.util.Util;

/**
 * A small menu that opens at a point and fades in: a column of actions, some greyed out, with lines between
 * groups. A click on an action runs it; a click anywhere else, or Escape, closes the menu. The keys move through it.
 */
final class PopupMenu {
    /** An action; a null item is a line between groups. danger draws it red, for one that removes something. */
    record Item(String label, boolean enabled, boolean danger, Runnable action) {
        static Item of(String label, boolean enabled, Runnable action) {
            return new Item(label, enabled, false, action);
        }
    }

    private static final int ROW = 14;
    private static final int LINE = 5;
    private static final int PAD = 3;

    private final Font font;
    private final List<Item> items;
    private final long openedAt = Util.getMillis();
    private final int x;
    private final int y;
    private final int width;
    private final int height;
    private int keyed = -1;

    PopupMenu(Font font, List<Item> items, int atX, int atY, int screenWidth, int screenHeight) {
        this.font = font;
        this.items = items;
        int widest = 0;
        int total = 2 * PAD;
        for (Item item : items) {
            widest = item == null ? widest : Math.max(widest, font.width(item.label()));
            total += item == null ? LINE : ROW;
        }
        this.width = widest + 20;
        this.height = total;
        // Kept on the screen: opened to the left or upwards when there is no room to the right or below.
        this.x = atX + width + 4 > screenWidth ? Math.max(2, atX - width) : atX;
        this.y = atY + height + 4 > screenHeight ? Math.max(2, atY - height) : atY;
    }

    private int top(int index) {
        int top = y + PAD;
        for (int i = 0; i < index; i++) {
            top += items.get(i) == null ? LINE : ROW;
        }
        return top;
    }

    private int itemAt(double mouseX, double mouseY) {
        if (mouseX < x || mouseX >= x + width) {
            return -1;
        }
        for (int i = 0; i < items.size(); i++) {
            int top = top(i);
            if (items.get(i) != null && mouseY >= top && mouseY < top + ROW) {
                return i;
            }
        }
        return -1;
    }

    void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        float in = Motion.easeOut(openedAt, 0, 140);
        int dy = Math.round((1 - in) * -3);
        graphics.fill(x + 2, y + 2 + dy, x + width + 2, y + height + 2 + dy, Motion.fade(0x50000000, in));
        graphics.fill(x, y + dy, x + width, y + height + dy, Motion.fade(0xF2161616, in));
        graphics.outline(x, y + dy, width, height, Motion.fade(0x40FFFFFF, in));
        int over = itemAt(mouseX, mouseY);
        if (over >= 0) {
            keyed = -1;
        }
        int lit = over >= 0 ? over : keyed;
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            int top = top(i) + dy;
            if (item == null) {
                graphics.fill(x + 6, top + 2, x + width - 6, top + 3, Motion.fade(0x22FFFFFF, in));
                continue;
            }
            if (i == lit && item.enabled()) {
                graphics.fill(x + 1, top, x + width - 1, top + ROW, Motion.fade(0x22FFFFFF, in));
                graphics.fill(x + 1, top + 2, x + 2, top + ROW - 2, Motion.fade(item.danger() ? PackList.PROBLEM : PackList.ACCENT, in));
            }
            int colour = !item.enabled() ? 0xFF5E5E5E : item.danger() ? PackList.PROBLEM : i == lit ? 0xFFFFFFFF : 0xFFD0D0D0;
            graphics.text(font, item.label(), x + 10, top + 3, Motion.fade(colour, in));
        }
    }

    /** True when the click ran an action or fell on the menu; the menu closes either way unless it fell on a line. */
    boolean click(double mouseX, double mouseY) {
        int index = itemAt(mouseX, mouseY);
        if (index >= 0 && items.get(index).enabled()) {
            items.get(index).action().run();
            return true;
        }
        return false;
    }

    boolean contains(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    /** Up and down move, Enter runs; false when the menu should close. */
    boolean key(KeyEvent event) {
        if (event.isEscape()) {
            return false;
        }
        if (event.isConfirmation()) {
            if (keyed >= 0) {
                items.get(keyed).action().run();
            }
            return false;
        }
        int step = event.isDown() ? 1 : event.isUp() ? -1 : 0;
        for (int tries = 0; step != 0 && tries < items.size(); tries++) {
            keyed = Math.floorMod((keyed < 0 && step < 0 ? 0 : keyed) + step, items.size());
            if (items.get(keyed) != null && items.get(keyed).enabled()) {
                break;
            }
        }
        return true;
    }
}
