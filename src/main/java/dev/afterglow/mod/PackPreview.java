package dev.afterglow.mod;

import dev.afterglow.core.LoadLog;
import dev.afterglow.core.LogDisclosure;
import dev.afterglow.core.PreviewLayout;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The selected pack: its picture as a small square logo (or its colours and initial when it has none) with its name
 * and what it is beside it, the buttons under that row (placed by the screen), and below them the load log: a bar
 * saying in a few words how the load went, which opens to the warnings and errors. It opens by itself when the pack
 * failed to load. A newly selected pack fades in over the last one, and the logo dims
 * while the Shader Toggle is off.
 */
final class PackPreview {
    static final int OK = 0xFF6FD67C;
    static final int INFO = 0xFFA0A0A0;
    static final int WARN = 0xFFFFD27A;
    private static final int LINE = 10;
    private static final int HEADING = 16;
    private static final int PAD = 4;
    /** Where an entry's text starts, after its dot. */
    private static final int INDENT = 7;

    private final Font font;
    private PackList.Pack current;
    private PackList.Pack previous;
    private String currentPatch;
    private final Motion change = new Motion(1, 9);
    private final Motion off = new Motion(0, 10);
    private PreviewLayout layout = PreviewLayout.of(0, 0, 200, 200);
    /** How far the log box is scrolled, in pixels, and how far it can be. */
    private int scroll;
    private int maxScroll;
    /** The log last shown: a new one (a reload) starts at the top again. */
    private LoadLog shownLog;
    /** Whether the log is open: closed until the bar is clicked, or the pack fails to load. */
    private final LogDisclosure disclosure = new LogDisclosure();

    PackPreview(Font font) {
        this.font = font;
    }

    void place(int x, int y, int width, int maxHeight) {
        layout = PreviewLayout.of(x, y, width, maxHeight);
    }

    /** Where the screen puts Pack Settings and Save Patch: under the logo and the name. */
    int buttonsY() {
        return layout.buttonsY();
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
        scroll = 0;
        if (current == null && previous == null) {
            current = pack;
            return;
        }
        previous = current;
        current = pack;
        change.snap(0);
        change.set(1);
    }

    /** A click on the log's bar opens or closes it; true when it was on the bar. */
    boolean clicked(double mouseX, double mouseY) {
        if (!layout.logFits() || !overBar(mouseX, mouseY)) {
            return false;
        }
        disclosure.toggle();
        return true;
    }

    private boolean overBar(double mouseX, double mouseY) {
        return mouseX >= layout.logX() && mouseX < layout.logX() + layout.logWidth() && mouseY >= layout.logY()
            && mouseY < layout.logY() + HEADING;
    }

    /** The mouse wheel over the log box scrolls it; true when it did. */
    boolean scrolled(double mouseX, double mouseY, double amount) {
        if (!overLog(mouseX, mouseY) || maxScroll <= 0) {
            return false;
        }
        scroll = Math.clamp(scroll - Math.round(amount * LINE), 0, maxScroll);
        return true;
    }

    private boolean overLog(double mouseX, double mouseY) {
        return mouseX >= layout.logX() && mouseX < layout.logX() + layout.logWidth() && mouseY >= layout.logY()
            && mouseY < layout.logY() + layout.logHeight();
    }

    /**
     * problem is why the pack in use is not fully running, or null; log is the load log of the pack shown when it is
     * the one in use, else null; empty is shown when there are no packs at all; patch is the patch shown, or null for
     * the pack itself.
     */
    void draw(GuiGraphicsExtractor graphics, boolean shadersOn, boolean inUse, boolean modified, String problem, LoadLog log,
            boolean empty, PatchView patch, float in, int mouseX, int mouseY) {
        off.set(!shadersOn);
        float dark = off.get();
        float t = change.get();
        int slide = Math.round((1 - in) * 8);
        int size = layout.logoSize();
        int lx = layout.logoX();
        int ly = layout.logoY() + slide;

        graphics.fill(lx, ly, lx + size, ly + size, Motion.fade(0x60000000, in));
        graphics.enableScissor(lx, ly, lx + size, ly + size);
        if (previous != null && t < 1) {
            logo(graphics, previous, lx, ly, size, in * (1 - t), 0);
        }
        if (current != null) {
            // The new logo comes in growing very slightly, as if coming into focus.
            logo(graphics, current, lx, ly, size, in * t, Math.round((1 - t) * 3));
        }
        if (dark > 0) {
            graphics.fill(lx, ly, lx + size, ly + size, Motion.fade(0xB0000000, dark * in));
        }
        graphics.disableScissor();
        graphics.outline(lx, ly, size, size, Motion.fade(0x30FFFFFF, in));

        int textY = layout.textY() + slide + Math.round((1 - t) * 4);
        float textIn = in * Math.max(0.15f, t);
        if (empty) {
            graphics.text(font, I18n.get("afterglow.preview.empty"), layout.textX(), textY, Motion.fade(0xFFFFFFFF, in));
            graphics.text(font, fit(I18n.get("afterglow.preview.empty.hint"), layout.textWidth()), layout.textX(),
                textY + 12, Motion.fade(0xFF8A8A8A, in));
            return;
        }
        if (current == null) {
            return;
        }
        List<Line> lines = new ArrayList<>();
        if (patch != null) {
            drawPatchHeader(graphics, patch, textY, textIn, inUse, modified, problem, mouseX, mouseY);
            patchLines(patch, lines);
        } else {
            drawPackHeader(graphics, textY, textIn, inUse, problem, mouseX, mouseY);
        }
        String label = I18n.get(lines.isEmpty() ? "afterglow.log.title" : "afterglow.log.titlePatch");
        Status status = logLines(shadersOn, inUse, problem, log, lines);
        drawLog(graphics, lines, label, status, log, slide, textIn, mouseX, mouseY);
    }

    /** The name, the version and author when the pack gives them, and what it is, beside the logo. */
    private void drawPackHeader(GuiGraphicsExtractor graphics, int textY, float textIn, boolean inUse, String problem,
            int mouseX, int mouseY) {
        int x = layout.textX();
        int width = layout.textWidth();
        String name = fit(current.shownName, width);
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
            graphics.text(font, fit(current.byline, width), x, lineY, Motion.fade(0xFFB4B4B4, textIn));
            lineY += 12;
        }
        String meta = current.missing ? I18n.get("afterglow.preview.missing") : current.meta;
        graphics.text(font, fit(meta, width), x, lineY, Motion.fade(current.missing ? PackList.PROBLEM : 0xFF707070, textIn));
        if (inUse && !current.missing) {
            String state = I18n.get(problem != null ? "afterglow.preview.notRunning" : "afterglow.preview.inUse");
            int colour = problem != null ? PackList.PROBLEM : PackList.ACCENT;
            int stateX = x + Math.min(font.width(meta), width) + 8;
            if (stateX + 6 + font.width(state) <= x + width) {
                graphics.fill(stateX, lineY + 3, stateX + 3, lineY + 6, Motion.fade(colour, textIn));
                graphics.text(font, state, stateX + 6, lineY, Motion.fade(colour, textIn));
                problemTip(problem, stateX, lineY, font.width(state) + 6, graphics, mouseX, mouseY);
            }
        }
    }

    /** The whole problem as a tooltip while the pointer is on "Not running". */
    private void problemTip(String problem, int tx, int ty, int tw, GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (problem != null && mouseX >= tx && mouseX < tx + tw && mouseY >= ty - 1 && mouseY < ty + 9) {
            graphics.setTooltipForNextFrame(font.split(Component.literal(problem), 300), mouseX, mouseY);
        }
    }

    /** A patch: its name with a PATCH tag, its pack, and how many options it sets. */
    private void drawPatchHeader(GuiGraphicsExtractor graphics, PatchView patch, int textY, float textIn, boolean inUse,
            boolean modified, String problem, int mouseX, int mouseY) {
        int x = layout.textX();
        int width = layout.textWidth();
        int tag = font.width("PATCH") + 8;
        String name = fit(patch.name(), width - tag - 6);
        graphics.text(font, name, x, textY, Motion.fade(0xFFFFFFFF, textIn));
        int tagX = x + font.width(name) + 6;
        graphics.outline(tagX, textY - 2, tag, 11, Motion.fade(PackList.ACCENT, textIn));
        graphics.text(font, "PATCH", tagX + 4, textY, Motion.fade(PackList.ACCENT, textIn));
        graphics.text(font, fit(I18n.get("afterglow.preview.patchOf", current.shownName), width), x, textY + 12, Motion.fade(0xFFB4B4B4, textIn));
        String count = patch.count() == 0 ? I18n.get("afterglow.preview.allDefault")
            : I18n.get(patch.count() == 1 ? "afterglow.preview.setsOne" : "afterglow.preview.sets", patch.count());
        int lineY = textY + 24;
        graphics.text(font, fit(count, width), x, lineY, Motion.fade(0xFF707070, textIn));
        if (inUse) {
            String state = I18n.get(problem != null ? "afterglow.preview.notRunning"
                : modified ? "afterglow.preview.modified" : "afterglow.preview.inUse");
            int colour = problem != null ? PackList.PROBLEM : PackList.ACCENT;
            int stateX = x + Math.min(font.width(count), width) + 8;
            if (stateX + 6 + font.width(state) <= x + width) {
                if (modified && problem == null) {
                    graphics.outline(stateX - 1, lineY + 2, 5, 5, Motion.fade(colour, textIn));
                } else {
                    graphics.fill(stateX, lineY + 3, stateX + 3, lineY + 6, Motion.fade(colour, textIn));
                }
                graphics.text(font, state, stateX + 6, lineY, Motion.fade(colour, textIn));
                problemTip(problem, stateX, lineY, font.width(state) + 6, graphics, mouseX, mouseY);
                if (modified && problem == null && mouseX >= stateX && mouseX < stateX + 6 + font.width(state) && mouseY >= lineY - 1
                        && mouseY < lineY + 9) {
                    graphics.setTooltipForNextFrame(font.split(Component.translatable("afterglow.preview.modified.tip"), 240), mouseX, mouseY);
                }
            }
        }
    }

    /** One line of the log box: its text, its colour, and the colour of the dot before it (0 for none). */
    private record Line(FormattedCharSequence text, int colour, int dot, boolean heading) {}

    /** What a patch sets, ahead of the load log. */
    private void patchLines(PatchView patch, List<Line> lines) {
        if (patch.unreadable()) {
            entry(lines, WARN, I18n.get("afterglow.preview.unreadable"));
        } else if (!patch.changes().isEmpty()) {
            lines.add(new Line(Component.translatable("afterglow.log.sets").getVisualOrderText(), 0xFF8A8A8A, 0, true));
            for (String change : patch.changes()) {
                entry(lines, INFO, change);
            }
        }
        if (patch.missing() > 0) {
            entry(lines, WARN, I18n.get(patch.missing() == 1 ? "afterglow.log.missingOne" : "afterglow.log.missing", patch.missing()));
        }
        if (!lines.isEmpty()) {
            lines.add(new Line(FormattedCharSequence.EMPTY, 0, 0, false));
            lines.add(new Line(Component.translatable("afterglow.log.title").getVisualOrderText(), 0xFF8A8A8A, 0, true));
        }
    }

    /** How the load went in a few words, for the bar ("Loaded", "4 warnings"), and whether the pack failed to load. */
    private record Status(String text, int colour, boolean failed) {}

    /** The load log's lines; returns what the bar says of them. */
    private Status logLines(boolean shadersOn, boolean inUse, String problem, LoadLog log, List<Line> lines) {
        if (!shadersOn) {
            entry(lines, INFO, I18n.get("afterglow.preview.off"));
            return new Status(I18n.get("afterglow.preview.off"), INFO, false);
        }
        if (!inUse) {
            entry(lines, INFO, I18n.get("afterglow.log.notLoaded.detail"));
            return new Status(I18n.get("afterglow.log.notLoaded"), INFO, false);
        }
        if (log == null && problem == null) {
            // In use, but no load has run yet: before a world opens, or for a frame or two after Apply.
            entry(lines, INFO, I18n.get("afterglow.log.notLoadedYet.detail"));
            return new Status(I18n.get("afterglow.log.notLoadedYet"), INFO, false);
        }
        if (log == null) {
            entry(lines, PackList.PROBLEM, problem);
            boolean failed = problem.startsWith("Failed");
            return new Status(I18n.get(failed ? "afterglow.log.failed" : "afterglow.log.problems"), failed ? PackList.PROBLEM : WARN,
                failed);
        }
        List<LoadLog.Entry> entries = log.entries();
        if (entries.isEmpty()) {
            entry(lines, INFO, I18n.get("afterglow.log.nothing"));
            return new Status(I18n.get("afterglow.log.nothing"), INFO, false);
        }
        // The headline (the failure, else "Loaded with ...") first, the rest in the order they came.
        LoadLog.Entry headline = log.headline();
        entry(lines, colour(headline.level()), headline.text());
        int warnings = 0;
        int errors = 0;
        for (LoadLog.Entry e : entries) {
            warnings += e.level() == LoadLog.Level.WARN ? 1 : 0;
            errors += e.level() == LoadLog.Level.ERROR ? 1 : 0;
            if (!e.equals(headline)) {
                entry(lines, colour(e.level()), e.text());
            }
        }
        entry(lines, INFO, I18n.get("afterglow.log.details"));
        List<String> parts = new ArrayList<>();
        if (errors > 0) {
            parts.add(I18n.get(errors == 1 ? "afterglow.log.error" : "afterglow.log.errors", errors));
        }
        if (warnings > 0) {
            parts.add(I18n.get(warnings == 1 ? "afterglow.log.warning" : "afterglow.log.warnings", warnings));
        }
        if (errors > 0) {
            return new Status(String.join(" · ", parts), PackList.PROBLEM, true);
        }
        return parts.isEmpty() ? new Status(I18n.get("afterglow.log.loaded"), OK, false) : new Status(String.join(" · ", parts), WARN, false);
    }

    private static int colour(LoadLog.Level level) {
        return switch (level) {
            case OK -> OK;
            case INFO -> INFO;
            case WARN -> WARN;
            case ERROR -> PackList.PROBLEM;
        };
    }

    /** An entry wrapped to the box, its dot on the first line. */
    private void entry(List<Line> lines, int colour, String text) {
        List<FormattedCharSequence> wrapped = font.split(Component.literal(text), Math.max(20, textRoom()));
        for (int i = 0; i < wrapped.size(); i++) {
            lines.add(new Line(wrapped.get(i), colour, i == 0 ? colour : 0, false));
        }
    }

    /** The width the log's text may take: the box less its padding, the dot and the scrollbar. */
    private int textRoom() {
        return layout.logWidth() - 2 * PAD - INDENT - 4;
    }

    /**
     * The bar: an arrow and the label, and how the load went at its right; open, the lines under it, clipped and
     * scrolled, with a scrollbar.
     */
    private void drawLog(GuiGraphicsExtractor graphics, List<Line> lines, String label, Status status, LoadLog log, int slide,
            float textIn, int mouseX, int mouseY) {
        int bx = layout.logX();
        int by = layout.logY() + slide;
        int bw = layout.logWidth();
        int bh = layout.logHeight();
        if (!layout.logFits()) {
            // No room for the box (a small window at a large GUI scale): its first line alone, so a failure still shows.
            // Only a failure, as the closed bar would say nothing more.
            Line first = lines.stream().filter(l -> l.dot() != 0 && l.colour() == PackList.PROBLEM).findFirst().orElse(null);
            if (first != null && status.failed() && bh >= 0) {
                String text = firstText(lines, first);
                String shown = fit(text, bw);
                graphics.text(font, shown, bx, by, Motion.fade(first.colour(), textIn));
                if (!shown.equals(text) && mouseX >= bx && mouseX < bx + bw && mouseY >= by - 1 && mouseY < by + 9) {
                    graphics.setTooltipForNextFrame(font.split(Component.literal(text), 300), mouseX, mouseY);
                }
            }
            return;
        }
        if (log != shownLog) {
            shownLog = log;
            scroll = 0;
        }
        boolean open = disclosure.open(log, status.failed());
        boolean hover = overBar(mouseX, mouseY);
        int boxHeight = open ? bh : HEADING;
        graphics.fill(bx, by, bx + bw, by + boxHeight, Motion.fade(hover ? 0x78000000 : 0x60000000, textIn));
        graphics.outline(bx, by, bw, boxHeight, Motion.fade(hover ? 0x60FFFFFF : 0x30FFFFFF, textIn));
        arrow(graphics, bx + PAD + 1, by + 4, open, Motion.fade(hover ? 0xFFFFFFFF : INFO, textIn));
        int labelX = bx + PAD + 9;
        int statusWidth = Math.min(font.width(status.text()), Math.max(0, bw - 2 * PAD - 9 - font.width(label) - 8));
        String statusText = fit(status.text(), statusWidth);
        graphics.text(font, fit(label, bw - 2 * PAD - 9), labelX, by + 4, Motion.fade(hover ? 0xFFFFFFFF : INFO, textIn));
        if (statusWidth > font.width("...")) {
            graphics.text(font, statusText, bx + bw - PAD - 1 - font.width(statusText), by + 4, Motion.fade(status.colour(), textIn));
        }
        if (!open) {
            maxScroll = 0;
            return;
        }
        graphics.fill(bx + 1, by + HEADING - 2, bx + bw - 1, by + HEADING - 1, Motion.fade(0x18FFFFFF, textIn));

        int top = by + HEADING + 2;
        int room = by + bh - PAD - top;
        int content = lines.size() * LINE;
        maxScroll = Math.max(0, content - room);
        scroll = Math.clamp(scroll, 0, maxScroll);
        graphics.enableScissor(bx + 1, top, bx + bw - 1, top + room);
        int y = top - scroll;
        for (Line line : lines) {
            if (y + LINE > top && y < top + room) {
                if (line.dot() != 0) {
                    graphics.fill(bx + PAD + 1, y + 3, bx + PAD + 4, y + 6, Motion.fade(line.dot(), textIn));
                }
                int textX = line.heading() ? bx + PAD + 1 : bx + PAD + INDENT;
                graphics.text(font, line.text(), textX, y, Motion.fade(line.colour(), textIn));
            }
            y += LINE;
        }
        graphics.disableScissor();
        if (maxScroll > 0) {
            int barHeight = Math.max(8, room * room / content);
            int barY = top + Math.round((room - barHeight) * (scroll / (float) maxScroll));
            int barX = bx + bw - 3;
            graphics.fill(barX, top, barX + 2, top + room, Motion.fade(0x14FFFFFF, textIn));
            graphics.fill(barX, barY, barX + 2, barY + barHeight, Motion.fade(overLog(mouseX, mouseY) ? 0x80FFFFFF : 0x50FFFFFF, textIn));
        }
    }

    /** A small triangle: pointing right when closed, down when open. */
    private static void arrow(GuiGraphicsExtractor graphics, int x, int y, boolean open, int colour) {
        for (int i = 0; i < 4; i++) {
            if (open) {
                graphics.fill(x + i, y + 2 + i, x + 7 - i, y + 3 + i, colour);
            } else {
                graphics.fill(x + 1 + i, y + i, x + 2 + i, y + 7 - i, colour);
            }
        }
    }

    /** The whole text of the entry that starts at first: its wrapped lines joined again. */
    private static String firstText(List<Line> lines, Line first) {
        StringBuilder text = new StringBuilder();
        int start = lines.indexOf(first);
        for (int i = start; i < lines.size() && (i == start || lines.get(i).dot() == 0 && !lines.get(i).heading()); i++) {
            StringBuilder part = new StringBuilder();
            lines.get(i).text().accept((index, style, codePoint) -> {
                part.appendCodePoint(codePoint);
                return true;
            });
            if (part.isEmpty()) {
                break;
            }
            text.append(text.isEmpty() ? "" : " ").append(part.toString().strip());
        }
        return text.toString();
    }

    private String fit(String text, int room) {
        return font.width(text) <= room ? text : font.plainSubstrByWidth(text, Math.max(0, room - font.width("..."))) + "...";
    }

    /** The pack's picture cut to a square from its middle; or its colours with its initial. */
    private void logo(GuiGraphicsExtractor graphics, PackList.Pack pack, int x, int y, int size, float alpha, int grow) {
        if (alpha <= 0.01f) {
            return;
        }
        int left = x - grow;
        int top = y - grow;
        int s = size + 2 * grow;
        if (pack.thumbnail != null) {
            // Never stretched: the largest square of the picture, from its middle.
            int side = Math.min(pack.thumbWidth, pack.thumbHeight);
            graphics.blit(RenderPipelines.GUI_TEXTURED, pack.thumbnail, left, top, (pack.thumbWidth - side) / 2f,
                (pack.thumbHeight - side) / 2f, s, s, side, side, pack.thumbWidth, pack.thumbHeight,
                Motion.fade(0xFFFFFFFF, alpha));
        } else {
            int a = pack.gradient[0] | 0xFF000000;
            int b = pack.gradient[1] | 0xFF000000;
            for (int i = 0; i < s; i += 2) {
                graphics.fill(left + i, top, Math.min(left + i + 2, left + s), top + s, Motion.fade(Motion.mix(a, b, i / (float) s), alpha));
            }
            graphics.fillGradient(left, top + s / 2, left + s, top + s, 0x00000000, Motion.fade(0x70000000, alpha));
            String initial = pack.shownName.isEmpty() ? "?" : pack.shownName.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            var pose = graphics.pose();
            pose.pushMatrix();
            pose.translate(left + s / 2f, top + s / 2f);
            pose.scale(2, 2);
            graphics.centeredText(font, Component.literal(initial), 0, -4, Motion.fade(0xD0FFFFFF, alpha));
            pose.popMatrix();
        }
        if (pack.missing) {
            graphics.fill(left, top, left + s, top + s, Motion.fade(0x90000000, alpha));
        }
    }
}
