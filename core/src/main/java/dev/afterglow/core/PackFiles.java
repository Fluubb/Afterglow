package dev.afterglow.core;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.stream.Stream;

public final class PackFiles implements AutoCloseable {
    private final Path root;
    private final Closeable owner;
    private BiFunction<String, String, String> transform;

    private PackFiles(Path root, Closeable owner) {
        this.root = root.normalize();
        this.owner = owner;
    }

    public static PackFiles open(Path pack) throws IOException, PackException {
        if (Files.isDirectory(pack)) {
            return new PackFiles(locateRoot(pack), null);
        }
        if (!Files.isRegularFile(pack)) {
            throw new PackException("pack not found: " + pack.getFileName(), null, 0);
        }
        FileSystem fs;
        try {
            fs = FileSystems.newFileSystem(pack);
        } catch (RuntimeException | IOException e) {
            throw new PackException("pack is not a folder or a zip: " + pack.getFileName(), null, 0);
        }
        try {
            return new PackFiles(locateRoot(fs.getPath("/")), fs);
        } catch (IOException | PackException e) {
            fs.close();
            throw e;
        }
    }

    /** Opens the pack called name inside shaderpacksDir. Any unusable name is a pack error, never a crash. */
    public static PackFiles openNamed(Path shaderpacksDir, String name) throws IOException, PackException {
        Path base = shaderpacksDir.toAbsolutePath().normalize();
        Path pack;
        try {
            pack = base.resolve(name).normalize();
        } catch (InvalidPathException e) {
            throw new PackException("pack name is not a valid file name: " + name, null, 0);
        }
        if (pack.equals(base) || !pack.startsWith(base)) {
            throw new PackException("pack name must be a file or folder inside shaderpacks: " + name, null, 0);
        }
        return open(pack);
    }

    private static Path locateRoot(Path base) throws IOException, PackException {
        if (Files.isDirectory(base.resolve("shaders"))) {
            return base;
        }
        try (Stream<Path> children = Files.list(base)) {
            List<Path> candidates = children.filter(p -> Files.isDirectory(p.resolve("shaders"))).toList();
            if (candidates.size() == 1) {
                return candidates.get(0);
            }
        }
        throw new PackException("pack has no shaders folder", null, 0);
    }

    /** What read has returned, by path, since the transform was last set. */
    private final java.util.Map<String, Optional<String>> texts = new java.util.concurrent.ConcurrentHashMap<>();
    /** The same before any transform: the options are discovered from these, then every file is read again with them applied. */
    private final java.util.Map<String, Optional<String>> untransformed = new java.util.concurrent.ConcurrentHashMap<>();

    /** The file a pack-relative path names, or null when there is none: missing, outside the pack, or not a name
     *  this file system can hold (a pack may write "minecraft:textures/..." or use characters Windows forbids). */
    private Path locate(String path) {
        Path p;
        try {
            p = root.resolve(path).normalize();
        } catch (InvalidPathException e) {
            return null;
        }
        return p.startsWith(root) && Files.isRegularFile(p) ? p : null;
    }

    /**
     * A file's text, as the current transform leaves it. Kept once read: a pack's common files are included by
     * every one of its programs. May be called from several threads; setTransform may not be while they read.
     */
    public Optional<String> read(String path) throws IOException {
        Optional<String> known = texts.get(path);
        if (known != null) {
            return known;
        }
        Optional<String> text = readNow(path);
        texts.put(path, text);
        return text;
    }

    private Optional<String> readNow(String path) throws IOException {
        Optional<String> plain = untransformed.get(path);
        if (plain == null) {
            plain = readFile(path);
            untransformed.put(path, plain);
        }
        BiFunction<String, String, String> applied = transform;
        return applied == null || plain.isEmpty() ? plain : Optional.of(applied.apply(path, plain.get()));
    }

    private Optional<String> readFile(String path) throws IOException {
        Path p = locate(path);
        if (p == null) {
            return Optional.empty();
        }
        String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        String normalised = text.replace("\r\n", "\n").replace('\r', '\n');
        return Optional.of(normalised);
    }

    /** Every file under shaders/, as paths relative to the pack root with forward slashes, sorted. */
    public List<String> listFiles() throws IOException {
        Path shaders = root.resolve("shaders");
        if (!Files.isDirectory(shaders)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(shaders)) {
            return walk.filter(Files::isRegularFile)
                .map(p -> root.relativize(p).toString().replace('\\', '/'))
                .sorted()
                .toList();
        }
    }

    /** Applied to the text of every file read from now on (path, text) -> text; null removes it. */
    public void setTransform(BiFunction<String, String, String> transform) {
        this.transform = transform;
        texts.clear();
    }

    /** A file's bytes, or nothing when it does not exist inside the pack. Not passed through the text transform. */
    public Optional<byte[]> readBytes(String path) throws IOException {
        Path p = locate(path);
        if (p == null) {
            return Optional.empty();
        }
        return Optional.of(Files.readAllBytes(p));
    }

    @Override
    public void close() throws IOException {
        if (owner != null) {
            owner.close();
        }
    }
}
