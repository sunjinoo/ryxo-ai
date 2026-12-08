package com.ryxo.ai.memory;

import com.ryxo.ai.core.EventBus;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What Lisa is allowed to remember. Nothing is written here unless the user said it, or approved it: an item always
 * records where it came from, so it can be reviewed, corrected or deleted.
 */
public final class MemoryStore {

    public static final String PREFERENCE = "preference";
    public static final String PROJECT = "project";
    public static final String FACT = "fact";
    public static final String[] CATEGORIES = {PREFERENCE, PROJECT, FACT};

    public static final class Item {
        public final String id;
        public String text;
        public String category;
        public final String created;
        public String source;
        public boolean approved;

        Item(String id, String text, String category, String created, String source, boolean approved) {
            this.id = id;
            this.text = text;
            this.category = category;
            this.created = created;
            this.source = source;
            this.approved = approved;
        }

        public Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", id);
            m.put("text", text);
            m.put("category", category);
            m.put("created", created);
            m.put("source", source);
            m.put("approved", approved);
            return m;
        }

        static Item fromJson(Map<String, Object> m) {
            return new Item(Json.str(m.get("id"), Util.shortId()), Json.str(m.get("text"), ""),
                    Json.str(m.get("category"), FACT), Json.str(m.get("created"), Util.nowIso()),
                    Json.str(m.get("source"), ""), Json.bool(m.get("approved"), true));
        }
    }

    private final Path file;
    private final List<Item> items = new ArrayList<Item>();

    public MemoryStore(Path dir) {
        try { Files.createDirectories(dir); } catch (IOException e) { Log.error("memory", "cannot create memory dir", e); }
        this.file = dir.resolve("memories.json");
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            Map<String, Object> root = Json.parseObject(Util.readText(file));
            for (Object o : Json.arr(root.get("items"))) items.add(Item.fromJson(Json.obj(o)));
        } catch (Exception e) {
            Log.warn("memory", "memory file unreadable: " + e.getMessage());
        }
    }

    private void save() {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        List<Object> list = new ArrayList<Object>();
        for (Item i : items) list.add(i.toJson());
        root.put("items", list);
        try {
            Util.writeText(file, Json.pretty(root));
        } catch (IOException e) {
            Log.error("memory", "cannot save memory", e);
        }
        EventBus.publish(EventBus.MEMORY, items.size());
    }

    public synchronized Item add(String text, String category, String source) {
        String clean = text == null ? "" : text.trim();
        if (clean.isEmpty()) return null;
        for (Item existing : items) {
            if (sameFact(existing.text, clean)) {
                existing.category = category;
                save();
                return existing;
            }
        }
        Item item = new Item(Util.shortId(), clean, category, Util.nowIso(), source, true);
        items.add(item);
        save();
        return item;
    }

    /** Two entries that say the same thing are one entry: the same words, or one fully inside the other. */
    public static boolean sameFact(String a, String b) {
        String na = normalize(a);
        String nb = normalize(b);
        if (na.isEmpty() || nb.isEmpty()) return false;
        if (na.equals(nb)) return true;
        return na.contains(nb) || nb.contains(na);
    }

    /** Lower case, no punctuation, no Arabic diacritics, single spaces: what the meaning looks like as text. */
    public static String normalize(String text) {
        if (text == null) return "";
        String s = text.toLowerCase();
        s = s.replaceAll("[\\u064B-\\u065F\\u0670]", "");
        s = s.replaceAll("[^\\p{L}\\p{N} ]", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    public synchronized void update(String id, String text, String category) {
        for (Item i : items) {
            if (i.id.equals(id)) {
                i.text = text;
                i.category = category;
                save();
                return;
            }
        }
    }

    public synchronized boolean delete(String id) {
        boolean removed = items.removeIf(i -> i.id.equals(id));
        if (removed) save();
        return removed;
    }

    public synchronized void clear() {
        items.clear();
        save();
    }

    public List<Item> all() { return new ArrayList<Item>(items); }

    public List<Item> byCategory(String category) {
        List<Item> out = new ArrayList<Item>();
        for (Item i : items) if (i.category.equals(category)) out.add(i);
        return out;
    }

    /** Plain keyword match over the remembered text. Retrieval, not a model call. */
    public List<Item> relevant(String query, int max) {
        List<Item> out = new ArrayList<Item>();
        if (query == null || query.trim().isEmpty()) return out;
        String[] words = query.toLowerCase().split("[^\\p{L}\\p{N}]+");
        for (Item i : items) {
            String t = i.text.toLowerCase();
            for (String w : words) {
                if (w.length() >= 3 && t.contains(w)) { out.add(i); break; }
            }
            if (out.size() >= max) break;
        }
        return out;
    }

    public String exportText() {
        StringBuilder sb = new StringBuilder();
        sb.append("RYXO AI memory export, ").append(Util.nowIso()).append("\n\n");
        for (String cat : CATEGORIES) {
            sb.append("## ").append(cat).append("\n");
            for (Item i : items) if (i.category.equals(cat)) sb.append("- ").append(i.text).append("\n");
            sb.append("\n");
        }
        return sb.toString();
    }

    public Path file() { return file; }
}
