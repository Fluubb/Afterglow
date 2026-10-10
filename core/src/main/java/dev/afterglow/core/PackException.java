package dev.afterglow.core;

public final class PackException extends Exception {
    private final String file;
    private final int line;

    public PackException(String message, String file, int line) {
        super(file == null ? message : file + (line > 0 ? ":" + line : "") + ": " + message);
        this.file = file;
        this.line = line;
    }

    public String file() {
        return file;
    }

    public int line() {
        return line;
    }
}
