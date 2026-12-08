package com.ryxo.ai.chat;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One conversation: the messages exactly as they were said, plus an optional end-of-conversation summary. */
public final class Conversation {
    public String id;
    public String title;
    public String created;
    public String updated;
    public boolean pinned;
    public boolean archived;
    public String folder = "";
    /** True once the owner named this conversation, so the automatic namer never overwrites a deliberate title. */
    public boolean renamed;
    public String modelId = "";
    public final List<Message> messages = new ArrayList<Message>();
    public Map<String, Object> summary;
    public boolean ended;
    public int memoriesWritten;

    public Conversation(String id) {
        this.id = id;
        this.title = "";
        this.created = Util.nowIso();
        this.updated = this.created;
    }

    public int totalTokens() {
        int t = 0;
        for (Message m : messages) t += m.tokens;
        return t;
    }

    public int countRole(String role) {
        int n = 0;
        for (Message m : messages) if (m.role.equals(role)) n++;
        return n;
    }

    public Message lastAssistant() {
        for (int i = messages.size() - 1; i >= 0; i--) if ("assistant".equals(messages.get(i).role)) return messages.get(i);
        return null;
    }

    public Message lastUser() {
        for (int i = messages.size() - 1; i >= 0; i--) if ("user".equals(messages.get(i).role)) return messages.get(i);
        return null;
    }

    public String displayTitle() {
        if (title != null && !title.isEmpty()) return title;
        Message first = null;
        for (Message m : messages) if ("user".equals(m.role)) { first = m; break; }
        return first == null ? com.ryxo.ai.core.I18n.t("shell.newConversation") : Util.ellipsis(first.text, 48);
    }

    public void touch() { updated = Util.nowIso(); }

    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("title", title);
        m.put("created", created);
        m.put("updated", updated);
        m.put("pinned", pinned);
        m.put("archived", archived);
        m.put("folder", folder);
        m.put("renamed", renamed);
        m.put("modelId", modelId);
        m.put("ended", ended);
        m.put("memoriesWritten", memoriesWritten);
        List<Object> msgs = new ArrayList<Object>();
        for (Message msg : messages) msgs.add(msg.toJson());
        m.put("messages", msgs);
        if (summary != null) m.put("summary", summary);
        return m;
    }

    public static Conversation fromJson(Map<String, Object> m) {
        Conversation c = new Conversation(Json.str(m.get("id"), Util.shortId()));
        c.title = Json.str(m.get("title"), "");
        c.created = Json.str(m.get("created"), Util.nowIso());
        c.updated = Json.str(m.get("updated"), c.created);
        c.pinned = Json.bool(m.get("pinned"), false);
        c.archived = Json.bool(m.get("archived"), false);
        c.folder = Json.str(m.get("folder"), "");
        c.renamed = Json.bool(m.get("renamed"), false);
        c.modelId = Json.str(m.get("modelId"), "");
        c.ended = Json.bool(m.get("ended"), false);
        c.memoriesWritten = Json.i(m.get("memoriesWritten"), 0);
        for (Object o : Json.arr(m.get("messages"))) c.messages.add(Message.fromJson(Json.obj(o)));
        if (m.get("summary") instanceof Map) c.summary = Json.obj(m.get("summary"));
        return c;
    }
}
