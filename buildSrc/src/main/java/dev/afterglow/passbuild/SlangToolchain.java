package dev.afterglow.passbuild;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The pinned Slang compiler: which release (gradle/slang.versions), where it is kept
 * (~/.gradle/caches/afterglow-slang/<version>/), and how it is fetched and checked.
 */
public record SlangToolchain(String version, String host, String sha256, File home) {
    /** What marks a home as fetched and checked: it holds the hash the archive had. */
    private static final String MARKER = ".afterglow-verified";

    public static SlangToolchain read(File versionsFile, File gradleUserHome) {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(versionsFile.toPath())) {
            properties.load(in);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + versionsFile + ": " + e.getMessage());
        }
        String version = properties.getProperty("version", "").strip();
        String host = host(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
        String sha = properties.getProperty("sha256." + host, "").strip().toLowerCase(Locale.ROOT);
        if (version.isEmpty() || sha.isEmpty()) {
            throw new IllegalStateException(versionsFile.getName() + " pins no Slang for this machine (" + host
                + "): it needs version= and sha256." + host + "=");
        }
        return new SlangToolchain(version, host, sha,
            new File(gradleUserHome, "caches/afterglow-slang/" + version));
    }

    /** The name Slang's releases give a host, such as linux-x86_64. */
    static String host(String osName, String osArch) {
        String os = osName.toLowerCase(Locale.ROOT);
        String arch = osArch.toLowerCase(Locale.ROOT);
        String cpu = arch.equals("aarch64") || arch.equals("arm64") ? "aarch64" : "x86_64";
        return (os.contains("win") ? "windows" : os.contains("mac") ? "macos" : "linux") + "-" + cpu;
    }

    public boolean windows() {
        return host.startsWith("windows");
    }

    public File slangc() {
        return new File(home, windows() ? "bin/slangc.exe" : "bin/slangc");
    }

    public String archiveName() {
        return "slang-" + version + "-" + host + (windows() ? ".zip" : ".tar.gz");
    }

    public String url() {
        return "https://github.com/shader-slang/slang/releases/download/v" + version + "/" + archiveName();
    }

    public boolean fetched() {
        try {
            return slangc().isFile()
                && Files.readString(home.toPath().resolve(MARKER), StandardCharsets.UTF_8).strip().equals(sha256);
        } catch (IOException e) {
            return false;
        }
    }

    /** Downloads the archive, checks its hash and unpacks it. Does nothing when that was done before. */
    public void fetch() throws IOException, InterruptedException {
        if (fetched()) {
            return;
        }
        Path parent = home.toPath().getParent();
        Files.createDirectories(parent);
        Path archive = Files.createTempFile(parent, "slang-", ".download");
        try {
            HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
            HttpResponse<Path> response = client.send(HttpRequest.newBuilder(URI.create(url())).build(),
                HttpResponse.BodyHandlers.ofFile(archive));
            if (response.statusCode() != 200) {
                throw new IllegalStateException("cannot download Slang " + version + ": " + url() + " answered "
                    + response.statusCode());
            }
            String actual = sha256(archive);
            if (!actual.equals(sha256)) {
                throw new IllegalStateException("Slang " + version + " (" + archiveName() + ") is not the archive "
                    + "that was pinned: expected SHA-256 " + sha256 + ", downloaded " + actual
                    + ". Nothing was unpacked.");
            }
            deleteTree(home.toPath());
            Files.createDirectories(home.toPath());
            if (windows()) {
                unzip(archive, home.toPath());
            } else {
                // The system's tar keeps the symbolic links between Slang's libraries; java.util.zip would not.
                Process tar = new ProcessBuilder("tar", "-xzf", archive.toString(), "-C", home.toString())
                    .redirectErrorStream(true).start();
                String output = new String(tar.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                if (tar.waitFor() != 0) {
                    throw new IllegalStateException("cannot unpack " + archiveName() + ": " + output.strip());
                }
            }
            if (!slangc().isFile()) {
                throw new IllegalStateException(archiveName() + " has no " + slangc().getName() + " under bin/");
            }
            Files.writeString(home.toPath().resolve(MARKER), sha256 + "\n", StandardCharsets.UTF_8);
        } finally {
            Files.deleteIfExists(archive);
        }
    }

    static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            for (int n; (n = in.read(buffer)) > 0; ) {
                digest.update(buffer, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void unzip(Path archive, Path into) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                Path target = into.resolve(entry.getName()).normalize();
                if (!target.startsWith(into)) {
                    throw new IllegalStateException("the archive has a path outside itself: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    try (OutputStream out = Files.newOutputStream(target)) {
                        zip.transferTo(out);
                    }
                }
            }
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }
}
