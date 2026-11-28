package dev.afterglow.mod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The selected pack, large: its picture (or its colours and initial when it has none), its name and what it is.
 * A newly selected pack fades in over the last one, and everything dims while shaders are switched off.
 */
final class PackPreview {
    private static final int TEXT_GAP = 8;

    private final Font font;
    private PackList.Pack current;
    private PackList.Pack previous;
    private String currentPatch;
    private int bottom;
    private final Motion change = new Motion(1, 9);
    private final Motion off = new Motion(0, 10);
    private int x;
    private int y;
    private int width;
    private int imageHeight;

    PackPreview(Font font) {
        this.font = font;
    }

    void place(int x, int y, int width, int maxHeight) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.imageHeight = Math.max(40, Math.min(width * 9 / 16, maxHeight - 64));
        this.bottom = y + maxHeight;
    }

    /** Where the text under the picture starts. */
    int textTop() {
        return y + imageHeight + TEXT_GAP;
    }

    /** Where something may go under the name and the lines about the pack, the same whichever pack is shown. */
    int belowText() {
        return textTop() + 38;
    }


    /**
     * What a patch is, as the preview shows it: its name, how many options it sets, a line for each ("Shadows: High
     * → Ultra"), how many it sets that the pack no longer has, and whether the pack's options could not be read.
     */
    record PatchView(String name, int count, List<String> changes, int missing, boolean unreadable) {}

    /** Shows the pack, or its patch when patch is not null. */
    void show(PackList.Pack pack, String patch) {
        if (pack == current && java.util.Objects.equals(patch, currentPatch)) {
            return;
        }
        currentPatch = patch;
        if (current == null && previous == null) {
            current = pack;
            return;
        }
        previous = current;
        current = pack;
        change.snap(0);
        change.set(1);
    }

    /**
     * problem is why the pack shown is not running, or null; empty is shown when there are no packs at all; patch is
     * the patch shown, or null for the pack itself.
     */
    void draw(GuiGraphicsExtractor graphics, boolean shadersOn, boolean inUse, boolean modified, String problem, boolean empty,
            PatchView patch, float in, int mouseX, int mouseY) {
        off.set(!shadersOn);
        float dark = off.get();
        float t = change.get();
        int slide = Math.round((1 - in) * 8);
        int top = y + slide;

        graphics.fill(x, top, x + width, top + imageHeight, Motion.fade(0x60000000, in));
        graphics.enableScissor(x, top, x + width, top + imageHeight);
        if (previous != null && t < 1) {
            image(graphics, previous, top, in * (1 - t), 0);
        }
        if (current != null) {
            // The new picture comes in growing very slightly, as if coming into focus.
            image(graphics, current, top, in * t, Math.round((1 - t) * 6));
            if (patch != null) {
                // A patch shows its pack's picture, labelled as a patch.
                int w = font.width("PATCH") + 8;
                int by = top + imageHeight - 16;
                graphics.fill(x + 6, by, x + 6 + w, by + 11, Motion.fade(0xC0000000, in * t));
                graphics.outline(x + 6, by, w, 11, Motion.fade(PackList.ACCENT, in * t));
                graphics.text(font, "PATCH", x + 10, by + 2, Motion.fade(PackList.ACCENT, in * t));
            }
        }
        if (dark > 0) {
            graphics.fill(x, top, x + width, top + imageHeight, Motion.fade(0xB0000000, dark * in));
            if (current != null) {
                graphics.centeredText(font, Component.translatable("afterglow.preview.off"), x + width / 2, top + imageHeight / 2 - 4,
                    Motion.fade(0xFFD0D0D0, dark * in));
            }
        }
        graphics.disableScissor();
        graphics.outline(x, top, width, imageHeight, Motion.fade(0x30FFFFFF, in));

        int textY = textTop() + slide + Math.round((1 - t) * 4);
        float textIn = in * Math.max(0.15f, t);
        if (empty) {
            graphics.text(font, I18n.get("afterglow.preview.empty"), x, textY, Motion.fade(0xFFFFFFFF, in));
            graphics.text(font, I18n.get("afterglow.preview.empty.hint"), x, textY + 12, Motion.fade(0xFF8A8A8A, in));
            return;
        }
        if (current == null) {
            return;
        }
        if (patch != null) {
            drawPatch(graphics, patch, textY, textIn, inUse, modified, problem, mouseX, mouseY);
            return;
        }
        String name = current.shownName;
        if (font.width(name) > width) {
            name = font.plainSubstrByWidth(name, width - font.width("...")) + "...";
        }
        graphics.text(font, name, x, textY, Motion.fade(0xFFFFFFFF, textIn));
        boolean overName = mouseX >= x && mouseX < x + font.width(name) && mouseY >= textY - 1 && mouseY < textY + 9;
        if (overName && (current.fileName != null || !name.equals(current.shownName))) {
            // The whole title, and the file it comes from when the pack names itself.
            List<FormattedCharSequence> tip = new ArrayList<>(font.split(Component.literal(current.shownName), 300));
            if (current.fileName != null) {
                tip.addAll(font.split(Component.literal(current.fileName).withStyle(ChatFormatting.GRAY), 300));
            }
            graphics.setTooltipForNextFrame(tip, mouseX, mouseY);
        }
        int lineY = textY + 12;
        if (current.byline != null) {
            // The version and author, when the pack gives them.
            String byline = current.byline;
            if (font.width(byline) > width) {
                byline = font.plainSubstrByWidth(byline, width - font.width("...")) + "...";
            }
            graphics.text(font, byline, x, lineY, Motion.fade(0xFFB4B4B4, textIn));
            lineY += 12;
        }
        String meta = current.missing ? I18n.get("afterglow.preview.missing") : current.meta;
        graphics.text(font, meta, x, lineY, Motion.fade(current.missing ? PackList.PROBLEM : 0xFF707070, textIn));
        if (inUse && !current.missing) {
            String state = problem != null ? I18n.get("afterglow.preview.notRunning") : I18n.get("afterglow.preview.inUse");
            int colour = problem != null ? PackList.PROBLEM : PackList.ACCENT;
            int stateX = x + font.width(meta) + 8;
            graphics.fill(stateX, lineY + 3, stateX + 3, lineY + 6, Motion.fade(colour, textIn));
            graphics.text(font, state, stateX + 6, lineY, Motion.fade(colour, textIn));
            problemTip(problem, stateX, lineY, font.width(state) + 6, graphics, mouseX, mouseY);
        }
        drawProblem(graphics, problem, belowText() + 28, textIn, mouseX, mouseY);
    }

    /** Under the buttons: why the pack in use is not running, wrapped to the pane; returns where the next line goes. */
    private int drawProblem(GuiGraphicsExtractor graphics, String problem, int py, float textIn, int mouseX, int mouseY) {
        if (problem == null) {
            return py;
        }
        List<FormattedCharSequence> lines = font.split(Component.literal(problem), width);
        // As many lines as fit above the foot (none in a small window: "Not running" shows it all on hover).
        int shown = Math.clamp((bottom - py) / 10, 0, Math.min(lines.size(), 4));
        for (int i = 0; i < shown; i++) {
            graphics.text(font, lines.get(i), x, py + i * 10, Motion.fade(PackList.PROBLEM, textIn));
        }
        if (lines.size() > shown && mouseX >= x && mouseX < x + width && mouseY >= py && mouseY < py + shown * 10) {
            graphics.setTooltipForNextFrame(font.split(Component.literal(problem), 300), mouseX, mouseY);
        }
        return py + shown * 10 + 6;
    }

    /** The whole problem as a tooltip while the pointer is on "Not running". */
    private void problemTip(String problem, int tx, int ty, int tw, GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (problem != null && mouseX >= tx && mouseX < tx + tw && mouseY >= ty - 1 && mouseY < ty + 9) {
            graphics.setTooltipForNextFrame(font.split(Component.literal(problem), 300), mouseX, mouseY);
        }
    }

    /** A patch: its name, its pack, how many options it sets, and under the buttons what it changes. */
    private void drawPatch(GuiGraphicsExtractor graphics, PatchView patch, int textY, float textIn, boolean inUse, boolean modified,
            String problem, int mouseX, int mouseY) {
        graphics.text(font, fit(patch.name(), width), x, textY, Motion.fade(0xFFFFFFFF, textIn));
        graphics.text(font, fit(I18n.get("afterglow.preview.patchOf", current.shownName), width), x, textY + 12, Motion.fade(0xFFB4B4B4, textIn));
        String count = patch.count() == 0 ? I18n.get("afterglow.preview.allDefault")
            : I18n.get(patch.count() == 1 ? "afterglow.preview.setsOne" : "afterglow.preview.sets", patch.count());
        int lineY = textY + 24;
        graphics.text(font, count, x, lineY, Motion.fade(0xFF707070, textIn));
        if (inUse) {
            String state = problem != null ? I18n.get("afterglow.preview.notRunning") : modified ? I18n.get("afterglow.preview.modified") : I18n.get("afterglow.preview.inUse");
            int colour = problem != null ? PackList.PROBLEM : PackList.ACCENT;
            int stateX = x + font.width(count) + 8;
            if (modified && problem == null) {
                graphics.outline(stateX - 1, lineY + 2, 5, 5, Motion.fade(colour, textIn));
            } else {
                graphics.fill(stateX, lineY + 3, stateX + 3, lineY + 6, Motion.fade(colour, textIn));
            }
            graphics.text(font, state, stateX + 6, lineY, Motion.fade(colour, textIn));
            problemTip(problem, stateX, lineY, font.width(state) + 6, graphics, mouseX, mouseY);
            if (modified && problem == null && mouseX >= stateX && mouseX < stateX + 6 + font.width(state) && mouseY >= lineY - 1 && mouseY < lineY + 9) {
                graphics.setTooltipForNextFrame(font.split(Component.translatable("afterglow.preview.modified.tip"), 240), mouseX, mouseY);
            }
        }
        int py = drawProblem(graphics, problem, belowText() + 26, textIn, mouseX, mouseY);
        if (patch.unreadable()) {
            graphics.text(font, fit(I18n.get("afterglow.preview.unreadable"), width), x, py, Motion.fade(0xFFFFD27A, textIn));
            return;
        }
        // What the patch changes, as many lines as there is room for above the foot; all of them on the count.
        List<String> changes = patch.changes();
        if (!changes.isEmpty() && mouseX >= x && mouseX < x + font.width(count) && mouseY >= lineY - 1 && mouseY < lineY + 9) {
            List<FormattedCharSequence> tip = new ArrayList<>();
            for (String change : changes.subList(0, Math.min(changes.size(), 24))) {
                tip.add(Component.literal(change).getVisualOrderText());
            }
            if (changes.size() > 24) {
                tip.add(Component.translatable("afterglow.preview.andMore", changes.size() - 24).withStyle(ChatFormatting.GRAY).getVisualOrderText());
            }
            graphics.setTooltipForNextFrame(tip, mouseX, mouseY);
        }
        int room = Math.max(0, (bottom - py) / 10);
        int noteLines = patch.missing() > 0 && room > 0 ? 1 : 0;
        int forChanges = room - noteLines;
        int shown = changes.size() <= forChanges ? changes.size() : Math.max(0, forChanges - 1);
        for (int i = 0; i < shown; i++) {
            graphics.text(font, fit(changes.get(i), width), x, py, Motion.fade(0xFFA0A0A0, textIn));
            py += 10;
        }
        if (shown < changes.size() && forChanges > 0) {
            graphics.text(font, fit(shown == 0 ? I18n.get("afterglow.preview.pointAtCount") : I18n.get("afterglow.preview.andMore", changes.size() - shown),
                width), x, py, Motion.fade(0xFF707070, textIn));
            py += 10;
        }
        if (noteLines > 0) {
            String note = patch.missing() == 1 ? "1 option is not in this version of the pack"
                : patch.missing() + " options are not in this version of the pack";
            graphics.text(font, fit(note, width), x, py, Motion.fade(0xFFFFD27A, textIn));
        }
    }

    private String fit(String text, int room) {
        return font.width(text) <= room ? text : font.plainSubstrByWidth(text, room - font.width("...")) + "...";
    }

    /** The pack's picture filling the frame, cut to its shape; or its colours with its initial. */
    private void image(GuiGraphicsExtractor graphics, PackList.Pack pack, int top, float alpha, int grow) {
        if (alpha <= 0.01f) {
            return;
        }
        int left = x - grow;
        int imageTop = top - grow * imageHeight / width;
        int w = width + 2 * grow;
        int h = imageHeight + 2 * grow * imageHeight / width;
        if (pack.thumbnail != null) {
            // Cover the frame: the largest part of the picture with the frame's shape, from its middle.
            float frame = w / (float) h;
            float picture = pack.thumbWidth / (float) pack.thumbHeight;
            int regionWidth = picture > frame ? Math.round(pack.thumbHeight * frame) : pack.thumbWidth;
            int regionHeight = picture > frame ? pack.thumbHeight : Math.round(pack.thumbWidth / frame);
            graphics.blit(RenderPipelines.GUI_TEXTURED, pack.thumbnail, left, imageTop, (pack.thumbWidth - regionWidth) / 2f,
                (pack.thumbHeight - regionHeight) / 2f, w, h, regionWidth, regionHeight, pack.thumbWidth, pack.thumbHeight,
                Motion.fade(0xFFFFFFFF, alpha));
        } else {
            int a = pack.gradient[0] | 0xFF000000;
            int b = pack.gradient[1] | 0xFF000000;
            for (int i = 0; i < w; i += 2) {
                graphics.fill(left + i, imageTop, Math.min(left + i + 2, left + w), imageTop + h, Motion.fade(Motion.mix(a, b, i / (float) w), alpha));
            }
            graphics.fillGradient(left, imageTop + h / 2, left + w, imageTop + h, 0x00000000, Motion.fade(0x70000000, alpha));
            String initial = pack.shownName.isEmpty() ? "?" : pack.shownName.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            var pose = graphics.pose();
            pose.pushMatrix();
            pose.translate(left + w / 2f, imageTop + h / 2f);
            pose.scale(3, 3);
            graphics.centeredText(font, Component.literal(initial), 0, -4, Motion.fade(0xD0FFFFFF, alpha));
            pose.popMatrix();
        }
        if (pack.missing) {
            graphics.fill(left, imageTop, left + w, imageTop + h, Motion.fade(0x90000000, alpha));
        }
    }
}
