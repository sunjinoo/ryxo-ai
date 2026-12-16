package com.ryxo.ai.chat;

import com.ryxo.ai.core.Json;

import java.util.LinkedHashMap;
import java.util.Map;

public final class Message {
    public final String id;
    public final String role;
    public String text;
    public final String ts;
    public final String model;
    public int tokens;
    /** The image this message carried, kept so the conversation can show it again. Empty for a text turn. */
    public String imagePath = "";

    public Message(String id, String role, String text, String ts, String model, int tokens) {
        this.id = id;
        this.role = role;
        this.text = text;
        this.ts = ts;
        this.model = model;
        this.tokens = tokens;
    }

    public static Message user(String text) { return user(text, ""); }

    public static Message user(String text, String imagePath) {
        Message m = new Message(com.ryxo.ai.core.Util.shortId(), "user", text, com.ryxo.ai.core.Util.nowIso(), "",
                estimate(text));
        m.imagePath = imagePath == null ? "" : imagePath;
        return m;
    }

    public static Message assistant(String text, String model) {
        return new Message(com.ryxo.ai.core.Util.shortId(), "assistant", text, com.ryxo.ai.core.Util.nowIso(), model, estimate(text));
    }

    public static int estimate(String text) {
        return text == null ? 0 : Math.max(1, text.length() / 4);
    }

    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("role", role);
        m.put("text", text);
        m.put("ts", ts);
        m.put("model", model);
        m.put("tokens", tokens);
        if (imagePath != null && !imagePath.isEmpty()) m.put("image", imagePath);
        return m;
    }

    public static Message fromJson(Map<String, Object> m) {
        Message out = new Message(Json.str(m.get("id"), ""), Json.str(m.get("role"), "user"),
                Json.str(m.get("text"), ""), Json.str(m.get("ts"), ""),
                Json.str(m.get("model"), ""), Json.i(m.get("tokens"), 0));
        out.imagePath = Json.str(m.get("image"), "");
        return out;
    }
}
