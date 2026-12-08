package com.ryxo.ai.chat;

import com.ryxo.ai.core.EventBus;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Conversations on disk, one JSON file each, plus the search the interface needs. */
public final class ConversationStore {

    private final Path dir;

    public ConversationStore(Path dir) {
        this.dir = dir;
        try { Files.createDirectories(dir); } catch (IOException e) { Log.error("chat", "cannot create conversations dir", e); }
    }

    public Path dir() { return dir; }

    public Path fileFor(String id) { return dir.resolve(id + ".json"); }

    public Conversation create(String modelId) {
        Conversation c = new Conversation(Util.shortId());
        c.modelId = modelId == null ? "" : modelId;
        save(c);
        EventBus.publish(EventBus.CONVERSATION, c);
        return c;
    }

    public void save(Conversation c) {
        c.touch();
        try {
            Util.writeText(fileFor(c.id), Json.pretty(c.toJson()));
        } catch (IOException e) {
            Log.error("chat", "cannot save conversation " + c.id, e);
        }
    }

    public Conversation load(String id) {
        Path p = fileFor(id);
        if (!Files.exists(p)) return null;
        try {
            return Conversation.fromJson(Json.parseObject(Util.readText(p)));
        } catch (Exception e) {
            Log.warn("chat", "cannot read conversation " + id + ": " + e.getMessage());
            return null;
        }
    }

    public void delete(String id) {
        try {
            Files.deleteIfExists(fileFor(id));
        } catch (IOException e) {
            Log.warn("chat", "cannot delete conversation " + id + ": " + e.getMessage());
        }
        EventBus.publish(EventBus.CONVERSATION, id);
    }

    /** Newest first, pinned first. */
    public List<Conversation> list(boolean includeArchived) {
        List<Conversation> out = new ArrayList<Conversation>();
        try (var stream = Files.list(dir)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (!p.getFileName().toString().endsWith(".json")) continue;
                try {
                    Conversation c = Conversation.fromJson(Json.parseObject(Util.readText(p)));
                    if (!includeArchived && c.archived) continue;
                    out.add(c);
                } catch (Exception e) {
                    Log.warn("chat", "skipping unreadable conversation " + p.getFileName());
                }
            }
        } catch (IOException e) {
            Log.warn("chat", "cannot list conversations: " + e.getMessage());
        }
        out.sort(Comparator.comparing((Conversation c) -> c.pinned ? 1 : 0).reversed()
                .thenComparing(c -> c.updated, Comparator.reverseOrder()));
        return out;
    }

    public List<Conversation> search(String query) {
        List<Conversation> all = list(true);
        if (query == null || query.trim().isEmpty()) return all;
        String q = query.toLowerCase().trim();
        List<Conversation> hits = new ArrayList<Conversation>();
        for (Conversation c : all) {
            boolean match = c.displayTitle().toLowerCase().contains(q);
            if (!match) {
                for (Message m : c.messages) {
                    if (m.text.toLowerCase().contains(q)) { match = true; break; }
                }
            }
            if (match) hits.add(c);
        }
        return hits;
    }

    public long storageBytes() { return Util.dirSize(dir); }

    public Map<String, Object> stats() {
        List<Conversation> all = list(true);
        int messages = 0;
        int tokens = 0;
        for (Conversation c : all) {
            messages += c.messages.size();
            tokens += c.totalTokens();
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("conversations", all.size());
        m.put("messages", messages);
        m.put("tokens", tokens);
        m.put("bytes", storageBytes());
        return m;
    }
}
