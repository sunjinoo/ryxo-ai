package com.ryxo.ai.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The notification and status centre.
 *
 * It records things that actually happened: a component finished installing, an install failed, the engine could not
 * start. It is a record, not decoration, so nothing is written here that did not take place.
 */
public final class Notifications {

    public static final class Entry {
        public final String ts;
        public final String kind;
        public final String title;
        public final String body;
        public final boolean read;

        Entry(String ts, String kind, String title, String body, boolean read) {
            this.ts = ts;
            this.kind = kind;
            this.title = title;
            this.body = body;
            this.read = read;
        }
    }

    private static final List<Entry> ENTRIES = new ArrayList<Entry>();
    private static boolean loaded;

    private Notifications() {}

    public static synchronized void record(String kind, String title, String body) {
        ensureLoaded();
        ENTRIES.add(0, new Entry(Util.nowIso(), kind, title, body == null ? "" : body, false));
        while (ENTRIES.size() > 200) ENTRIES.remove(ENTRIES.size() - 1);
        save();
        EventBus.publish(EventBus.NOTIFICATION, title);
    }

    public static synchronized List<Entry> recent(int max) {
        ensureLoaded();
        List<Entry> out = new ArrayList<Entry>();
        for (Entry e : ENTRIES) {
            if (out.size() >= max) break;
            out.add(e);
        }
        return out;
    }

    public static synchronized int unread() {
        ensureLoaded();
        int n = 0;
        for (Entry e : ENTRIES) if (!e.read) n++;
        return n;
    }

    public static synchronized void markAllRead() {
        ensureLoaded();
        List<Entry> copy = new ArrayList<Entry>(ENTRIES);
        ENTRIES.clear();
        for (Entry e : copy) ENTRIES.add(new Entry(e.ts, e.kind, e.title, e.body, true));
        save();
    }

    public static synchronized void clear() {
        ensureLoaded();
        ENTRIES.clear();
        save();
    }

    private static Path file() {
        return AppPaths.root().resolve("notifications.json");
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        Path f = file();
        if (!Files.isRegularFile(f)) return;
        try {
            Map<String, Object> root = Json.parseObject(Util.readText(f));
            for (Object o : Json.arr(root.get("entries"))) {
                Map<String, Object> m = Json.obj(o);
                ENTRIES.add(new Entry(Json.str(m.get("ts"), ""), Json.str(m.get("kind"), "info"),
                        Json.str(m.get("title"), ""), Json.str(m.get("body"), ""), Json.bool(m.get("read"), false)));
            }
        } catch (Exception e) {
            Log.warn("notifications", "cannot read the notification file: " + e.getMessage());
        }
    }

    private static void save() {
        List<Object> list = new ArrayList<Object>();
        for (Entry e : ENTRIES) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("ts", e.ts);
            m.put("kind", e.kind);
            m.put("title", e.title);
            m.put("body", e.body);
            m.put("read", e.read);
            list.add(m);
        }
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("entries", list);
        try {
            Util.writeText(file(), Json.pretty(root));
        } catch (IOException e) {
            Log.warn("notifications", "cannot save: " + e.getMessage());
        }
    }
}
