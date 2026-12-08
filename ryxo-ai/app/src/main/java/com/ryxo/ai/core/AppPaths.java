package com.ryxo.ai.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Where RYXO AI keeps its data. Nothing here is shared with RYXO Desktop. */
public final class AppPaths {
    private static Path root;
    private static Path models;
    private static Path runtimes;
    private static Path conversations;
    private static Path memory;
    private static Path kb;
    private static Path logs;
    private static Path exports;
    private static Path cache;
    private static Path extensions;
    private static Path workflows;
    private static Path tmp;
    private static Path settingsFile;

    private AppPaths() {}

    public static synchronized void init(Path overrideRoot) {
        Path r = overrideRoot;
        if (r == null) {
            String env = System.getenv("RYXO_AI_HOME");
            if (env != null && !env.trim().isEmpty()) r = Paths.get(env.trim());
        }
        if (r == null) {
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("win")) {
                String appData = System.getenv("APPDATA");
                r = Paths.get(appData != null ? appData : System.getProperty("user.home"), "RYXO AI");
            } else if (os.contains("mac")) {
                r = Paths.get(System.getProperty("user.home"), "Library", "Application Support", "RYXO AI");
            } else {
                String xdg = System.getenv("XDG_DATA_HOME");
                Path base = (xdg != null && !xdg.trim().isEmpty())
                        ? Paths.get(xdg.trim())
                        : Paths.get(System.getProperty("user.home"), ".local", "share");
                r = base.resolve("ryxo-ai");
            }
        }
        root = r.toAbsolutePath();
        models = root.resolve("models");
        runtimes = root.resolve("runtimes");
        conversations = root.resolve("conversations");
        memory = root.resolve("memory");
        kb = root.resolve("knowledge");
        logs = root.resolve("logs");
        exports = root.resolve("exports");
        cache = root.resolve("cache");
        extensions = root.resolve("extensions");
        workflows = root.resolve("workflows");
        tmp = root.resolve("tmp");
        settingsFile = root.resolve("settings.json");
        for (Path p : new Path[]{root, models, runtimes, conversations, memory, kb, logs, exports, cache, extensions, workflows, tmp}) {
            try { Files.createDirectories(p); } catch (IOException e) { throw new IllegalStateException("Cannot create " + p, e); }
        }
    }

    public static synchronized void ensureInit() {
        if (root == null) init(null);
    }

    public static Path root() { ensureInit(); return root; }
    public static Path models() { ensureInit(); return models; }
    public static Path runtimes() { ensureInit(); return runtimes; }
    public static Path conversations() { ensureInit(); return conversations; }
    public static Path memory() { ensureInit(); return memory; }
    public static Path knowledge() { ensureInit(); return kb; }
    public static Path logs() { ensureInit(); return logs; }
    public static Path exports() { ensureInit(); return exports; }
    public static Path cache() { ensureInit(); return cache; }
    public static Path extensions() { ensureInit(); return extensions; }
    public static Path workflows() { ensureInit(); return workflows; }
    public static Path tmp() { ensureInit(); return tmp; }
    public static Path settingsFile() { ensureInit(); return settingsFile; }
}
