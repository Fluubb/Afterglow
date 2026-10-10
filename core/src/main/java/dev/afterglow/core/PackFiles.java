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
import java.util.stream.Stream;

public final class PackFiles implements AutoCloseable {
    private final Path root;
    private final Closeable owner;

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

    public Optional<String> read(String path) throws IOException {
        Path p = root.resolve(path).normalize();
        if (!p.startsWith(root) || !Files.isRegularFile(p)) {
            return Optional.empty();
        }
        String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        return Optional.of(text.replace("\r\n", "\n").replace('\r', '\n'));
    }

    @Override
    public void close() throws IOException {
        if (owner != null) {
            owner.close();
        }
    }
}
