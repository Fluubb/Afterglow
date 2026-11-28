package dev.afterglow.core;

/**
 * Where the shader pack screen puts the selected pack's parts, in GUI pixels: its square logo at the top left, its
 * title and the lines about it beside the logo, the buttons under that row, and the load log in the rest.
 */
public record PreviewLayout(int logoX, int logoY, int logoSize, int textX, int textY, int textWidth, int buttonsY,
        int logX, int logY, int logWidth, int logHeight) {
    /** The title, the byline and the line of facts, 12 pixels each less the last line's gap. */
    static final int TEXT_HEIGHT = 34;
    static final int LOGO_GAP = 8;
    static final int ROW_GAP = 8;
    static final int BUTTON_HEIGHT = 20;
    /** The log box's heading and one line: a shorter box is not drawn, and one line of status takes its place. */
    public static final int MIN_LOG_HEIGHT = 26;

    /** The layout of a pane at x, y that is width wide and height high. */
    public static PreviewLayout of(int x, int y, int width, int height) {
        int logo = Math.clamp(width / 5, 40, 64);
        int header = Math.max(logo, TEXT_HEIGHT);
        int textY = y + (logo - TEXT_HEIGHT) / 2;
        int buttonsY = y + header + ROW_GAP;
        int logY = buttonsY + BUTTON_HEIGHT + ROW_GAP;
        return new PreviewLayout(x, y, logo, x + logo + LOGO_GAP, Math.max(y, textY), width - logo - LOGO_GAP, buttonsY,
            x, logY, width, Math.max(0, y + height - logY));
    }

    /** Whether the log box has room; otherwise the preview shows its headline as one line at logY. */
    public boolean logFits() {
        return logHeight >= MIN_LOG_HEIGHT;
    }
}
