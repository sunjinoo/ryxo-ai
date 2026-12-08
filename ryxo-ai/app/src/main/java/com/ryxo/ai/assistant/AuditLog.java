package com.ryxo.ai.assistant;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Every action Lisa takes on the machine, what she said she would do, and how it ended. */
public final class AuditLog {

    public static final class Entry {
        public final String ts;
        public final String action;
        public final String target;
        public final boolean ok;
        public final String note;

        Entry(String ts, String action, String target, boolean ok, String note) {
            this.ts = ts;
            this.action = action;
            this.target = target;
            this.ok = ok;
            this.note = note;
        }

        public String line() {
            return ts + "  " + action + (target.isEmpty() ? "" : " " + target) + "  " + (ok ? "ok" : "failed")
                    + (note.isEmpty() ? "" : "  " + note);
        }
    }

    private final Path file;
    private final List<Entry> entries = new ArrayList<Entry>();

    public AuditLog(Path dir) {
        try { Files.createDirectories(dir); } catch (IOException e) { }
        this.file = dir.resolve("audit.jsonl");
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file)) {
                if (line.trim().isEmpty()) continue;
                Map<String, Object> m = Json.parseObject(line);
                entries.add(new Entry(Json.str(m.get("ts"), ""), Json.str(m.get("action"), ""),
                        Json.str(m.get("target"), ""), Json.bool(m.get("ok"), false), Json.str(m.get("note"), "")));
            }
        } catch (Exception ignored) { }
    }

    public synchronized void record(String action, String target, boolean ok, String note) {
        Entry e = new Entry(Util.nowIso(), action, target, ok, note == null ? "" : note);
        entries.add(e);
        while (entries.size() > 2000) entries.remove(0);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("ts", e.ts);
        m.put("action", e.action);
        m.put("target", e.target);
        m.put("ok", e.ok);
        m.put("note", e.note);
        try {
            Files.write(file, (Json.write(m) + System.lineSeparator()).getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }

    public List<Entry> recent(int n) {
        List<Entry> out = new ArrayList<Entry>(entries);
        if (out.size() <= n) return out;
        return new ArrayList<Entry>(out.subList(out.size() - n, out.size()));
    }

    public Path file() { return file; }
}
