package com.ryxo.ai.crypto;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hands the engine a readable path for an encrypted component.
 *
 * Components are stored encrypted and decrypted on first use into the cache directory, because the inference engines
 * need a real file to map. The decrypted copy is deleted when the application exits, and any copy whose size no
 * longer matches its header is decrypted again rather than trusted. The exit hook goes in on every run that opens a
 * component, including a run that finds the copy already decrypted: a run after a crash would otherwise reuse a
 * plaintext copy it never promised to delete.
 */
public final class ComponentVault {

    private static final Map<String, Path> OPEN = new ConcurrentHashMap<String, Path>();
    private static volatile boolean hookInstalled;

    private ComponentVault() {}

    public static synchronized Path plaintext(String componentId, Path encrypted) throws IOException {
        return plaintext(componentId, encrypted, ".bin");
    }

    /**
     * Same, but the decrypted copy keeps a file suffix, so tools that decide by extension, such as the archive
     * unpacker, still recognise what they are given.
     */
    public static synchronized Path plaintext(String componentId, Path encrypted, String suffix) throws IOException {
        if (!Files.isRegularFile(encrypted)) throw new IOException("component is not installed: " + encrypted);
        // Installed before the cache is consulted, not only after a decrypt. A run that finds the plaintext already
        // there still has to remove it at exit, which is what makes the promise hold after a crash or a forced quit.
        installHook();
        InstallKey key = InstallKey.loadOrCreate();
        Path cache = AppPaths.cache().resolve("components");
        Files.createDirectories(cache);
        String ext = suffix == null || suffix.isEmpty() ? ".bin" : suffix;
        Path target = cache.resolve(Util.safeName(componentId) + "-" + key.keyIdHex() + ext);
        ComponentCipher.Header header = ComponentCipher.readHeader(encrypted);
        if (!header.componentId.equals(componentId)) {
            throw new IOException("this file holds '" + header.componentId + "', not '" + componentId + "'");
        }
        if (Files.isRegularFile(target) && Files.size(target) == header.plainSize) {
            OPEN.put(componentId, target);
            return target;
        }
        ComponentCipher.decrypt(encrypted, target, componentId, key);
        OPEN.put(componentId, target);
        Log.info("ComponentVault", "decrypted " + componentId + " into the cache for this run");
        return target;
    }

    /** Delete every decrypted copy. Runs from the exit hook; the self-test calls it directly. */
    public static synchronized void clearCache() {
        Path cache = AppPaths.cache().resolve("components");
        OPEN.clear();
        if (!Files.isDirectory(cache)) return;
        try {
            Files.list(cache).forEach(p -> {
                try {
                    if (Files.isDirectory(p)) Util.deleteTree(p);
                    else Files.deleteIfExists(p);
                } catch (IOException e) {
                    Log.warn("ComponentVault", "cannot delete " + p + ": " + e.getMessage());
                }
            });
        } catch (IOException e) {
            Log.warn("ComponentVault", "cannot list " + cache + ": " + e.getMessage());
        }
    }

    private static void installHook() {
        if (hookInstalled) return;
        hookInstalled = true;
        Runtime.getRuntime().addShutdownHook(new Thread(ComponentVault::clearCache, "ryxo-cache-clear"));
    }
}
