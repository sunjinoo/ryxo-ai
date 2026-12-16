package com.ryxo.ai.ext;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Extensions: a folder per extension holding manifest.json and a jar. The manifest is validated before anything is
 * loaded, permissions are declared up front, each extension gets its own class loader and its own data folder, and
 * nothing is enabled without the user saying so.
 */
public final class ExtensionManager {

    public static final Set<String> KNOWN_PERMISSIONS = new LinkedHashSet<String>(List.of(
            "files.read", "files.write", "chat.read", "chat.write", "memory.read", "tools.invoke", "network"));

    public static final class Info {
        public String id = "";
        public String name = "";
        public String version = "";
        public String description = "";
        public String author = "";
        public int apiVersion;
        public String main = "";
        public final List<String> permissions = new ArrayList<String>();
        public boolean enabled;
        public String error = "";
        public Path folder;
        public final List<String> log = new ArrayList<String>();

        public Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", id);
            m.put("enabled", enabled);
            return m;
        }
    }

    private final Path dir;
    private final Path stateFile;
    private final List<Info> extensions = new ArrayList<Info>();
    private final Map<String, URLClassLoader> loaders = new LinkedHashMap<String, URLClassLoader>();
    private final Map<String, RyxoExtension> active = new LinkedHashMap<String, RyxoExtension>();

    public ExtensionManager(Path dir) {
        this.dir = dir;
        this.stateFile = dir.resolve(".state.json");
        try { Files.createDirectories(dir); } catch (IOException e) { Log.error("ext", "cannot create extensions dir", e); }
        scan();
    }

    public synchronized void scan() {
        extensions.clear();
        Set<String> enabledIds = new LinkedHashSet<String>();
        if (Files.exists(stateFile)) {
            try {
                Map<String, Object> state = Json.parseObject(Util.readText(stateFile));
                for (Object o : Json.arr(state.get("enabled"))) enabledIds.add(String.valueOf(o));
            } catch (Exception e) {
                Log.warn("ext", "extension state unreadable: " + e.getMessage());
            }
        }
        if (!Files.isDirectory(dir)) return;
        try (var stream = Files.list(dir)) {
            for (Path folder : (Iterable<Path>) stream::iterator) {
                if (!Files.isDirectory(folder)) continue;
                Info info = readManifest(folder);
                info.enabled = enabledIds.contains(info.id);
                extensions.add(info);
            }
        } catch (IOException e) {
            Log.warn("ext", "cannot list extensions: " + e.getMessage());
        }
    }

    /** Reads and validates one folder without installing anything. Public for the developer surface. */
    public static Info readManifest(Path folder) {
        Info info = new Info();
        info.folder = folder;
        Path manifest = folder.resolve("manifest.json");
        if (!Files.exists(manifest)) {
            info.id = folder.getFileName().toString();
            info.error = "manifest.json is missing";
            return info;
        }
        try {
            Map<String, Object> m = Json.parseObject(Util.readText(manifest));
            info.id = Json.str(m.get("id"), "");
            info.name = Json.str(m.get("name"), info.id);
            info.version = Json.str(m.get("version"), "");
            info.description = Json.str(m.get("description"), "");
            info.author = Json.str(m.get("author"), "");
            info.apiVersion = Json.i(m.get("apiVersion"), 0);
            info.main = Json.str(m.get("main"), "");
            for (String p : Json.strList(m.get("permissions"))) info.permissions.add(p);
            List<String> problems = new ArrayList<String>();
            if (!info.id.matches("[a-z0-9][a-z0-9._-]{2,63}")) problems.add("id must be lower case letters, digits, dot, dash or underscore");
            if (info.version.isEmpty()) problems.add("version is missing");
            if (info.apiVersion != 1) problems.add("apiVersion must be 1");
            if (info.main.isEmpty()) problems.add("main class is missing");
            for (String p : info.permissions) if (!KNOWN_PERMISSIONS.contains(p)) problems.add("unknown permission '" + p + "'");
            Path jar = folder.resolve("extension.jar");
            if (!Files.isRegularFile(jar)) problems.add("extension.jar is missing");
            info.error = String.join("; ", problems);
        } catch (Exception e) {
            info.error = "manifest.json cannot be read: " + e.getMessage();
        }
        return info;
    }

    public List<Info> all() { return new ArrayList<Info>(extensions); }

    public Info byId(String id) {
        for (Info i : extensions) if (i.id.equals(id)) return i;
        return null;
    }

    public synchronized boolean enable(String id) {
        Info info = byId(id);
        if (info == null) return false;
        if (!info.error.isEmpty()) {
            info.log.add("refused to enable: " + info.error);
            return false;
        }
        try {
            URLClassLoader loader = new URLClassLoader(new URL[]{info.folder.resolve("extension.jar").toUri().toURL()},
                    ExtensionManager.class.getClassLoader());
            Class<?> cls = Class.forName(info.main, true, loader);
            Object instance = cls.getDeclaredConstructor().newInstance();
            if (!(instance instanceof RyxoExtension)) {
                info.log.add("the main class does not implement RyxoExtension");
                loader.close();
                return false;
            }
            RyxoExtension ext = (RyxoExtension) instance;
            Path dataDir = dir.resolve(info.id).resolve("data");
            Files.createDirectories(dataDir);
            final Info target = info;
            ext.activate(new RyxoExtension.ExtensionHost() {
                @Override public void log(String message) {
                    target.log.add(Util.nowIso() + " " + message);
                    while (target.log.size() > 100) target.log.remove(0);
                }

                @Override public Path dataDir() { return dataDir; }
            });
            loaders.put(id, loader);
            active.put(id, ext);
            info.enabled = true;
            info.log.add(Util.nowIso() + " enabled");
            saveState();
            return true;
        } catch (Exception e) {
            info.log.add("failed to start: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
            Log.error("ext", "extension " + id + " failed to start", e);
            return false;
        }
    }

    public synchronized void disable(String id) {
        RyxoExtension ext = active.remove(id);
        if (ext != null) {
            try { ext.deactivate(); } catch (Exception e) { Log.warn("ext", "deactivate failed: " + e.getMessage()); }
        }
        URLClassLoader loader = loaders.remove(id);
        if (loader != null) {
            try { loader.close(); } catch (IOException ignored) { }
        }
        Info info = byId(id);
        if (info != null) {
            info.enabled = false;
            info.log.add(Util.nowIso() + " disabled");
        }
        saveState();
    }

    public synchronized void remove(String id) {
        disable(id);
        Info info = byId(id);
        if (info == null) return;
        try {
            Util.deleteTree(info.folder);
        } catch (IOException e) {
            Log.warn("ext", "cannot remove extension folder: " + e.getMessage());
        }
        extensions.remove(info);
        saveState();
    }

    private void saveState() {
        Map<String, Object> state = new LinkedHashMap<String, Object>();
        List<Object> enabled = new ArrayList<Object>();
        for (Info i : extensions) if (i.enabled) enabled.add(i.id);
        state.put("enabled", enabled);
        try {
            Util.writeText(stateFile, Json.pretty(state));
        } catch (IOException e) {
            Log.warn("ext", "cannot save extension state: " + e.getMessage());
        }
    }

    public Path dir() { return dir; }

    public void shutdown() {
        for (String id : new ArrayList<String>(active.keySet())) disable(id);
    }
}
