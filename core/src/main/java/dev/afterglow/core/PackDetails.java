package dev.afterglow.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** What the shader pack screen shows of a pack besides its name: its size, its picture and its colours. */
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
        try {
            if (Files.isDirectory(pack)) {
                for (String name : THUMBNAILS) {
                    Path file = pack.resolve(name);
                    if (Files.isRegularFile(file) && Files.size(file) <= MAX_THUMBNAIL_BYTES) {
                        return Files.readAllBytes(file);
                    }
                }
                return null;
            }
            if (!Files.isRegularFile(pack)) {
                return null;
            }
            try (ZipFile zip = new ZipFile(pack.toFile())) {
                for (String name : THUMBNAILS) {
                    ZipEntry entry = zip.getEntry(name);
                    if (entry != null && !entry.isDirectory() && entry.getSize() <= MAX_THUMBNAIL_BYTES) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            byte[] bytes = in.readNBytes(MAX_THUMBNAIL_BYTES + 1);
                            return bytes.length > MAX_THUMBNAIL_BYTES ? null : bytes;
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
