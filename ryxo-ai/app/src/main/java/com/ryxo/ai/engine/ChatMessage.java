package com.ryxo.ai.engine;

public final class ChatMessage {
    public static final String SYSTEM = "system";
    public static final String USER = "user";
    public static final String ASSISTANT = "assistant";

    public final String role;
    public final String content;
    /** A local image file this turn carries, or empty. Only a vision engine can use it. */
    public final String imagePath;

    public ChatMessage(String role, String content) { this(role, content, ""); }

    public ChatMessage(String role, String content, String imagePath) {
        this.role = role;
        this.content = content == null ? "" : content;
        this.imagePath = imagePath == null ? "" : imagePath;
    }

    public boolean hasImage() { return !imagePath.isEmpty(); }

    public static ChatMessage system(String text) { return new ChatMessage(SYSTEM, text); }
    public static ChatMessage user(String text) { return new ChatMessage(USER, text); }
    public static ChatMessage user(String text, String imagePath) { return new ChatMessage(USER, text, imagePath); }
    public static ChatMessage assistant(String text) { return new ChatMessage(ASSISTANT, text); }
}
