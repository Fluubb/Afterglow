package dev.afterglow.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** What the shader pack screen shows of a pack besides its name: its size, picture, colours, and what it says of itself. */
public final class PackDetails {
    /** A pack.png larger than this is not a thumbnail, and is left out. */
    public static final int MAX_THUMBNAIL_BYTES = 2 * 1024 * 1024;
    /** Where a pack may keep its picture, in order: beside the shaders folder, or in it. */
    private static final String[] THUMBNAILS = {"pack.png", "shaders/pack.png"};

    private PackDetails() {}

    /** The size of a zip, or of everything in a folder, in bytes; -1 when it cannot be read. */
    public static long size(Path pack) {
        try {
            if (!Files.isDirectory(pack)) {
                return Files.size(pack);
            }
            try (Stream<Path> files = Files.walk(pack)) {
                return files.filter(Files::isRegularFile).mapToLong(file -> {
                    try {
                        return Files.size(file);
                    } catch (IOException e) {
                        return 0;
                    }
                }).sum();
            }
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    /** A size as a player would say it: 512 B, 12 KB, 1.5 MB, 14 MB; empty for an unknown size. */
    public static String sizeLabel(long bytes) {
        if (bytes < 0) {
            return "";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return Math.round(kb) + " KB";
        }
        double mb = kb / 1024.0;
        return mb < 10 ? String.format(Locale.ROOT, "%.1f MB", mb) : Math.round(mb) + " MB";
    }

    /** The bytes of the pack's pack.png, or null when it has none, or one too large to be a thumbnail. */
    public static byte[] thumbnail(Path pack) {
        return read(pack, THUMBNAILS, MAX_THUMBNAIL_BYTES);
    }

    /**
     * What a pack says of itself in a pack.properties beside its pack.png: title, version and author, each null when
     * it does not say. Iris and OptiFine read only the files they know in the shaders folder, so the file changes
     * nothing for them.
     */
    public record Info(String title, String version, String author) {
        public static final Info NONE = new Info(null, null, null);
    }

    /** The longest a title, version or author is shown; the rest is cut. */
    public static final int MAX_INFO_LENGTH = 64;
    private static final int MAX_INFO_BYTES = 16 * 1024;
    private static final String[] INFO_FILES = {"pack.properties", "shaders/pack.properties"};

    /** What the pack says of itself; Info.NONE when it has no pack.properties or it cannot be read. */
    public static Info info(Path pack) {
        byte[] bytes = read(pack, INFO_FILES, MAX_INFO_BYTES);
        if (bytes == null) {
            return Info.NONE;
        }
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(new String(bytes, StandardCharsets.UTF_8)));
        } catch (IOException | IllegalArgumentException e) {
            return Info.NONE;
        }
        Info info = new Info(value(properties, "title"), value(properties, "version"), value(properties, "author"));
        return info.equals(Info.NONE) ? Info.NONE : info;
    }

    private static String value(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null) {
            return null;
        }
        // One line of plain text: line breaks become spaces, and a colour code cannot reach the screen.
        value = value.replaceAll("[\\p{Cntrl}§]+", " ").replaceAll(" {2,}", " ").strip();
        if (value.isEmpty()) {
            return null;
        }
        return value.length() > MAX_INFO_LENGTH ? value.substring(0, MAX_INFO_LENGTH) : value;
    }

    /** The first of names in the pack (a zip or a folder) no larger than limit bytes, or null. */
    private static byte[] read(Path pack, String[] names, int limit) {
        try {
            if (Files.isDirectory(pack)) {
                for (String name : names) {
                    Path file = pack.resolve(name);
                    if (Files.isRegularFile(file) && Files.size(file) <= limit) {
                        return Files.readAllBytes(file);
                    }
                }
                return null;
            }
            if (!Files.isRegularFile(pack)) {
                return null;
            }
            try (ZipFile zip = new ZipFile(pack.toFile())) {
                for (String name : names) {
                    ZipEntry entry = zip.getEntry(name);
                    if (entry != null && !entry.isDirectory() && entry.getSize() <= limit) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            byte[] bytes = in.readNBytes(limit + 1);
                            return bytes.length > limit ? null : bytes;
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
        return null;
    }

    /**
     * Two opaque colours for the pack's band, from its name, so a pack keeps them from one visit to the next:
     * a hue anywhere from the blue of the evening sky round through violet and red to amber, as the sky at dusk,
     * and a second further along it.
     */
    public static int[] gradient(String name) {
        int hash = name.toLowerCase(Locale.ROOT).hashCode();
        hash ^= hash >>> 16;
        hash *= 0x45D9F3B;
        hash ^= hash >>> 16;
        // Blue (205 degrees) round through violet and red to amber (405 = 45 degrees).
        float start = 205 + (hash & 0xFFFF) / 65535f * 200;
        float shift = 30 + ((hash >>> 16) & 0xFF) / 255f * 40;
        float value = 0.70f + ((hash >>> 24) & 0xFF) / 255f * 0.15f;
        return new int[] {hsv(start, 0.62f, value), hsv(start + shift, 0.72f, value - 0.22f)};
    }

    private static int hsv(float degrees, float saturation, float value) {
        float hue = (degrees % 360) / 60;
        int sector = (int) hue;
        float f = hue - sector;
        float p = value * (1 - saturation);
        float q = value * (1 - saturation * f);
        float t = value * (1 - saturation * (1 - f));
        float[] rgb = switch (sector) {
            case 0 -> new float[] {value, t, p};
            case 1 -> new float[] {q, value, p};
            case 2 -> new float[] {p, value, t};
            case 3 -> new float[] {p, q, value};
            case 4 -> new float[] {t, p, value};
            default -> new float[] {value, p, q};
        };
        return 0xFF000000 | Math.round(rgb[0] * 255) << 16 | Math.round(rgb[1] * 255) << 8 | Math.round(rgb[2] * 255);
    }
}
