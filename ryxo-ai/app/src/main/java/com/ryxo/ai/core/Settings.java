package com.ryxo.ai.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persistent settings: one JSON document, atomic writes, dotted keys, change listeners. */
public final class Settings {
    private final Path file;
    private Map<String, Object> data;
    private final List<Runnable> listeners = new ArrayList<Runnable>();

    private Settings(Path file, Map<String, Object> data) {
        this.file = file;
        this.data = data;
    }

    public static Settings load(Path file) {
        Map<String, Object> data = defaults();
        if (Files.exists(file)) {
            try {
                Map<String, Object> stored = Json.parseObject(Util.readText(file));
                merge(data, stored);
            } catch (Exception e) {
                Log.warn("settings", "settings.json unreadable, defaults used: " + e.getMessage());
                try {
                    Files.move(file, file.resolveSibling("settings.corrupt-" + System.currentTimeMillis() + ".json"));
                } catch (IOException ignored) { }
            }
        }
        return new Settings(file, data);
    }

    @SuppressWarnings("unchecked")
    private static void merge(Map<String, Object> base, Map<String, Object> over) {
        for (Map.Entry<String, Object> e : over.entrySet()) {
            Object b = base.get(e.getKey());
            if (b instanceof Map && e.getValue() instanceof Map) {
                merge((Map<String, Object>) b, (Map<String, Object>) e.getValue());
            } else {
                base.put(e.getKey(), e.getValue());
            }
        }
    }

    /** A fresh install starts in the language of the machine, when the interface has that language. */
    private static String defaultUiLanguage() {
        String tag = java.util.Locale.getDefault().getLanguage();
        for (String code : I18n.AVAILABLE) if (code.equalsIgnoreCase(tag)) return code;
        return "en";
    }

    public static Map<String, Object> defaults() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("general", Json.map("language", "en", "startup", "dashboard", "minimizeToTray", true,
                "notifications", true, "confirmDestructive", true, "defaultPage", "home"));
        m.put("appearance", Json.map("mode", "dark", "accent", "electric-blue", "density", "comfortable",
                "fontScale", 1.0, "chatLayout", "bubbles", "sidebarWidth", 248, "sidebarCollapsed", false,
                "animations", "normal", "reducedMotion", false, "transparency", true, "background", ""));
        m.put("models", Json.map("active", "", "downloadDir", "", "contextTokens", 4096, "temperature", 0.7,
                "maxTokens", 1024, "autoSelect", true, "defaultModel", "", "threads", 0, "gpuLayers", 0));
        m.put("voice", Json.map("enabled", true, "inputDevice", "", "outputDevice", "", "wakeWord", "lisa",
                "wakeEnabled", false, "shortcut", "Ctrl+Shift+L", "profile", "natural", "language", "ar",
                "speed", 1.0, "volume", 0.8, "pitch", 1.0, "vad", true, "autoListen", false, "pauseMs", 600));
        m.put("memory", Json.map("enabled", true, "autoSummaries", true,
                "categories", new ArrayList<Object>(List.of("preference", "project", "fact")), "retentionDays", 0));
        m.put("personal", Json.map("enabled", true, "style", "balanced", "language", "auto",
                "instructions", "", "useContext", true));
        m.put("language", Json.map("ui", defaultUiLanguage(), "chat", "auto", "stt", "ar", "tts", "ar", "autoDetect", true,
                "rtl", true, "regional", "EG"));
        m.put("privacy", Json.map("localOnly", true, "micPermission", "ask", "filePermission", "ask",
                "toolPermission", "ask", "extensionPermission", "ask", "diagnostics", true));
        m.put("performance", Json.map("threads", 0, "gpuLayers", 0, "loadStrategy", "on-demand",
                "background", true, "idleUnloadMin", 15, "profile", "balanced", "batteryAware", true,
                "gamingMode", false));
        m.put("storage", Json.map("modelsDir", "", "cleanupDays", 0));
        m.put("shortcuts", Json.map("open", "Ctrl+Alt+R", "newChat", "Ctrl+N", "lisa", "Ctrl+Shift+L",
                "voiceToggle", "Ctrl+Shift+V", "stop", "Esc", "search", "Ctrl+F", "sidebar", "Ctrl+B",
                "settings", "Ctrl+,"));
        m.put("updates", Json.map("checkOnStart", true, "channel", "stable", "lastCheck", ""));
        m.put("advanced", Json.map("experimental", false, "logLevel", "info"));
        m.put("linking", Json.map("linked", false, "desktopRoot", "", "desktopDataDir", "",
                "desktopVersion", "", "token", "", "permissions", new ArrayList<Object>(),
                "sharedFolders", new ArrayList<Object>(), "linkedAt", ""));
        m.put("firstRun", Json.map("completed", false, "edition", ""));
        m.put("ui", Json.map("dashboardWidgets", new ArrayList<Object>(List.of("greeting", "model",
                "quick-actions", "recent", "storage", "resources"))));
        return m;
    }

    @SuppressWarnings("unchecked")
    public Object get(String dotted) {
        String[] parts = dotted.split("\\.");
        Object cur = data;
        for (String p : parts) {
            if (!(cur instanceof Map)) return null;
            cur = ((Map<String, Object>) cur).get(p);
        }
        return cur;
    }

    public String getString(String dotted, String def) { return Json.str(get(dotted), def); }
    public int getInt(String dotted, int def) { return Json.i(get(dotted), def); }
    public long getLong(String dotted, long def) { return Json.lng(get(dotted), def); }
    public double getDouble(String dotted, double def) { return Json.dbl(get(dotted), def); }
    public boolean getBool(String dotted, boolean def) { return Json.bool(get(dotted), def); }
    public List<String> getList(String dotted) { return Json.strList(get(dotted)); }

    @SuppressWarnings("unchecked")
    public void set(String dotted, Object value) {
        String[] parts = dotted.split("\\.");
        Map<String, Object> cur = data;
        for (int i = 0; i < parts.length - 1; i++) {
            Object next = cur.get(parts[i]);
            if (!(next instanceof Map)) {
                next = new LinkedHashMap<String, Object>();
                cur.put(parts[i], next);
            }
            cur = (Map<String, Object>) next;
        }
        cur.put(parts[parts.length - 1], value);
        save();
        fire();
    }

    public void setAll(Map<String, Object> values) {
        for (Map.Entry<String, Object> e : values.entrySet()) setQuiet(e.getKey(), e.getValue());
        save();
        fire();
    }

    @SuppressWarnings("unchecked")
    public void setQuiet(String dotted, Object value) {
        String[] parts = dotted.split("\\.");
        Map<String, Object> cur = data;
        for (int i = 0; i < parts.length - 1; i++) {
            Object next = cur.get(parts[i]);
            if (!(next instanceof Map)) {
                next = new LinkedHashMap<String, Object>();
                cur.put(parts[i], next);
            }
            cur = (Map<String, Object>) next;
        }
        cur.put(parts[parts.length - 1], value);
    }

    public Map<String, Object> raw() { return data; }

    public void save() {
        try {
            Util.writeText(file, Json.pretty(data));
        } catch (IOException e) {
            Log.error("settings", "cannot save settings: " + e.getMessage(), e);
        }
    }

    public void resetDefaults() {
        data = defaults();
        save();
        fire();
    }

    public void exportTo(Path p) throws IOException { Util.writeText(p, Json.pretty(data)); }

    @SuppressWarnings("unchecked")
    public void importFrom(Path p) throws IOException {
        Map<String, Object> stored = Json.parseObject(Util.readText(p));
        Map<String, Object> fresh = defaults();
        merge(fresh, stored);
        data = fresh;
        save();
        fire();
    }

    public void addListener(Runnable r) { listeners.add(r); }

    private void fire() {
        for (Runnable r : new ArrayList<Runnable>(listeners)) {
            try { r.run(); } catch (RuntimeException e) { Log.warn("settings", "listener failed: " + e); }
        }
    }
}
