package com.ryxo.ai.assistant;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Which desktop actions Lisa may take. Each one is asked once, and the answer is remembered until it is changed. */
public final class PermissionStore {

    public static final String ASK = "ask";
    public static final String ALLOWED = "allowed";
    public static final String DENIED = "denied";

    private final Path file;
    private final Map<String, String> states = new LinkedHashMap<String, String>();

    public PermissionStore(Path dir) {
        try { Files.createDirectories(dir); } catch (IOException e) { Log.error("assistant", "cannot create assistant dir", e); }
        this.file = dir.resolve("permissions.json");
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            Map<String, Object> root = Json.parseObject(Util.readText(file));
            for (Map.Entry<String, Object> e : root.entrySet()) states.put(e.getKey(), Json.str(e.getValue(), ASK));
        } catch (Exception e) {
            Log.warn("assistant", "permission file unreadable: " + e.getMessage());
        }
    }

    private void save() {
        Map<String, Object> root = new LinkedHashMap<String, Object>(states);
        try {
            Util.writeText(file, Json.pretty(root));
        } catch (IOException e) {
            Log.warn("assistant", "cannot save permissions: " + e.getMessage());
        }
    }

    public String state(String actionId) { return states.getOrDefault(actionId, ASK); }

    public void set(String actionId, String state) {
        states.put(actionId, state);
        save();
    }

    public void reset(String actionId) {
        states.remove(actionId);
        save();
    }

    public Map<String, String> all() { return new LinkedHashMap<String, String>(states); }
}
