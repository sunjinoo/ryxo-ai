package com.ryxo.ai.engine;

import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.models.Downloader;
import com.ryxo.ai.models.ModelFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.HashSet;
import java.util.Set;

/** Fetches, verifies and unpacks the runtime components the engines need. None of them ship in the installer. */
public final class RuntimeManager {

    private final RuntimeCatalog catalog;
    private final Path runtimesDir;

    public RuntimeManager(RuntimeCatalog catalog, Path runtimesDir) {
        this.catalog = catalog;
        this.runtimesDir = runtimesDir;
        try { Files.createDirectories(runtimesDir); } catch (IOException e) { Log.warn("runtime", "cannot create runtimes dir: " + e.getMessage()); }
    }

    public RuntimeCatalog catalog() { return catalog; }
    public Path dir() { return runtimesDir; }

    public Path componentDir(RuntimeComponent c) { return runtimesDir.resolve(c.id).resolve(c.version); }

    public boolean installed(RuntimeComponent c) {
        if (c == null) return false;
        return findBinary(c) != null;
    }

    /**
     * Where the runtime binary can be run from.
     *
     * A runtime installed by the installer sits as an encrypted archive, so it is decrypted into the cache, unpacked
     * there once, and run from that copy, which is deleted when the application exits. A runtime installed the older
     * way, already unpacked in the data directory, is used where it is.
     */
    public Path findBinary(RuntimeComponent c) {
        if (c == null) return null;
        Path direct = componentDir(c).resolve(c.binary);
        if (Files.isExecutable(direct)) return direct;
        Path unpacked = search(runtimesDir.resolve(c.id), c.binary);
        if (unpacked != null) return unpacked;
        Path encrypted = componentDir(c).resolve(c.fileName() + ".ryxo");
        if (!Files.isRegularFile(encrypted)) return null;
        try {
            String name = c.fileName();
            int dot = name.indexOf('.');
            String suffix = dot > 0 ? name.substring(dot) : ".bin";
            Path archive = com.ryxo.ai.crypto.ComponentVault.plaintext("runtime:" + c.id, encrypted, suffix);
            Path dir = com.ryxo.ai.core.AppPaths.cache().resolve("components")
                    .resolve("rt-" + c.id + "-" + c.version);
            Path found = search(dir, c.binary);
            if (found == null) {
                Util.deleteTree(dir);
                Files.createDirectories(dir);
                Archives.extract(archive, dir);
                makeExecutable(dir);
                found = search(dir, c.binary);
            }
            if (found == null) {
                Log.warn("runtime", c.binary + " is not inside the installed archive for " + c.id);
            }
            return found;
        } catch (Exception e) {
            Log.error("runtime", "cannot open the encrypted runtime " + c.id, e);
            return null;
        }
    }

    private static Path search(Path root, String binary) {
        if (root == null || !Files.isDirectory(root)) return null;
        try (var stream = Files.walk(root, 5)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (p.getFileName().toString().equals(binary) && Files.isRegularFile(p)) return p;
            }
        } catch (IOException ignored) { }
        return null;
    }

    /** Blocking install: download, verify the publisher's checksum, unpack, and make the binaries executable. */
    public boolean installNow(RuntimeComponent c, Downloader.Progress cb) {
        try {
            Files.createDirectories(runtimesDir);
            Path cache = runtimesDir.resolve(".cache");
            Files.createDirectories(cache);
            Path archive = cache.resolve(c.fileName());
            ModelFile file = new ModelFile(c.fileName(), c.url, c.bytes, c.sha256);
            if (!Files.exists(archive) || (c.bytes > 0 && Files.size(archive) != c.bytes)) {
                Downloader.Outcome out = Downloader.fetch(file, archive, new Downloader.Control(), cb);
                if (!out.ok) {
                    Log.error("runtime", "download failed for " + c.id + ": " + out.error, null);
                    return false;
                }
            }
            Path target = componentDir(c);
            Util.deleteTree(target);
            Files.createDirectories(target);
            Archives.extract(archive, target);
            makeExecutable(target);
            Log.info("runtime", "installed " + c.id + " " + c.version + " into " + target);
            return installed(c);
        } catch (Exception e) {
            Log.error("runtime", "install failed for " + c.id, e);
            return false;
        }
    }

    public void uninstall(RuntimeComponent c) {
        try {
            Util.deleteTree(runtimesDir.resolve(c.id));
        } catch (IOException e) {
            Log.warn("runtime", "cannot remove " + c.id + ": " + e.getMessage());
        }
    }

    private static void makeExecutable(Path root) throws IOException {
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) return;
        Set<PosixFilePermission> perms = new HashSet<PosixFilePermission>();
        perms.add(PosixFilePermission.OWNER_READ);
        perms.add(PosixFilePermission.OWNER_WRITE);
        perms.add(PosixFilePermission.OWNER_EXECUTE);
        perms.add(PosixFilePermission.GROUP_READ);
        perms.add(PosixFilePermission.GROUP_EXECUTE);
        perms.add(PosixFilePermission.OTHERS_READ);
        perms.add(PosixFilePermission.OTHERS_EXECUTE);
        try (var stream = Files.walk(root)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (!Files.isRegularFile(p)) continue;
                String name = p.getFileName().toString();
                if (name.contains(".") && !name.startsWith("llama") && !name.startsWith("whisper")) continue;
                try { Files.setPosixFilePermissions(p, perms); } catch (UnsupportedOperationException ignored) { }
            }
        }
    }

    public String status(String kind) {
        String platform = RuntimeCatalog.platformId();
        RuntimeComponent c = catalog.forPlatform(kind, platform, false);
        if (c == null) return "No " + kind + " runtime is recorded for " + platform + ".";
        if (installed(c)) return c.id + " " + c.version + " is installed.";
        return c.id + " " + c.version + " is not installed (" + Util.humanBytes(c.bytes) + ").";
    }
}
