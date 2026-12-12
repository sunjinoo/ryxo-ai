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
        // The plaintext keeps its original name, in a directory of its own per component.
        //
        // It used to be one flat file named after the component id plus a suffix, which rewrote the name: a model
        // shard arrived as "engine<name>.gguf-<hash>.bin", and llama.cpp refuses a split model whose first shard does
        // not end in -00001-of-00002.gguf, so a two-shard model could never load from the cache. The hash belongs in
        // the directory name, where nothing reads it as part of a file name.
        String ext = suffix == null || suffix.isEmpty() ? ".bin" : suffix;
        String original = encrypted.getFileName().toString();
        if (original.toLowerCase(java.util.Locale.ROOT).endsWith(".ryxo")) {
            original = original.substring(0, original.length() - ".ryxo".length());
        }
        if (original.isEmpty()) original = Util.safeName(componentId) + ext;
        // The directory is named for the family the component belongs to - "engine", "runtime" - so every shard of one
        // model lands in the same folder, which is where llama.cpp looks for the rest of a split model.
        String family = componentId;
        int colon = family.indexOf(':');
        if (colon > 0) family = family.substring(0, colon);
        Path target = cache.resolve(Util.safeName(family) + "-" + key.keyIdHex()).resolve(original);
        ComponentCipher.Header header = ComponentCipher.readHeader(encrypted);
        if (!header.componentId.equals(componentId)) {
            throw new IOException("this file holds '" + header.componentId + "', not '" + componentId + "'");
        }
        Files.createDirectories(target.getParent());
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
