package com.ryxo.ai.chat;

import com.ryxo.ai.core.EventBus;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.TokenListener;
import com.ryxo.ai.memory.MemoryStore;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Sends a turn: builds the context, streams the reply, keeps both sides of the conversation on disk. */
public final class ChatService {

    public interface Stream {
        void onToken(String piece);

        void onDone(Message assistantMessage, ContextBuilder.Context context);

        void onError(String message);
    }

    private final ConversationStore store;
    private final MemoryStore memory;
    private final EngineManager engines;
    private final ModelManager models;
    private final Settings settings;
    private Supplier<List<String>> knowledgeSnippets = ArrayList::new;
    private volatile boolean busy;

    public ChatService(ConversationStore store, MemoryStore memory, EngineManager engines, ModelManager models,
                       Settings settings) {
        this.store = store;
        this.memory = memory;
        this.engines = engines;
        this.models = models;
        this.settings = settings;
        if (ContextBuilder.topicPolicy == null || ContextBuilder.topicPolicy.isEmpty()) {
            ContextBuilder.topicPolicy = com.ryxo.ai.editions.TopicPolicy.UNRESTRICTED;
        }
    }

    public void setKnowledgeSupplier(Supplier<List<String>> supplier) { this.knowledgeSnippets = supplier; }

    public boolean busy() { return busy; }

    public Conversation newConversation() {
        ModelSpec active = models == null ? null : models.activeSpec();
        return store.create(active == null ? "" : active.id);
    }

    public void send(Conversation c, String text, Stream cb) { send(c, text, "", cb); }

    /**
     * A turn with a picture attached. The image goes to the engine as a local file path, and only a vision engine can
     * use it; on a text-only engine the caller is expected to have said so before getting here.
     */
    public void send(Conversation c, String text, String imagePath, Stream cb) {
        boolean hasImage = imagePath != null && !imagePath.isEmpty();
        if ((text == null || text.trim().isEmpty()) && !hasImage) return;
        Message user = Message.user(text == null ? "" : text.trim(), hasImage ? imagePath : "");
        c.messages.add(user);
        store.save(c);
        rememberIfAsked(c, text.trim());
        if (c.title == null || c.title.isEmpty() || com.ryxo.ai.chat.ConversationNaming.needsRenaming(c)) {
            c.title = com.ryxo.ai.chat.ConversationNaming.name(c);
            store.save(c);
        }
        run(c, cb);
    }

    public void regenerate(Conversation c, Stream cb) {
        Message last = c.lastAssistant();
        if (last != null) c.messages.remove(last);
        store.save(c);
        run(c, cb);
    }

    public void continueLast(Conversation c, Stream cb) {
        run(c, cb);
    }

    public void stop() { engines.cancel(); }

    private void run(Conversation c, Stream cb) {
        if (busy) {
            cb.onError(com.ryxo.ai.chat.Persona.t("busy"));
            return;
        }
        ModelSpec active = activeModel();
        int budget = Math.max(512, settings.getInt("models.contextTokens", 4096) - settings.getInt("models.maxTokens", 512));
        ContextBuilder.Context ctx = ContextBuilder.build(c, lastUserText(c), budget, memory,
                knowledgeSnippets == null ? new ArrayList<String>() : knowledgeSnippets.get(), null);
        StringBuilder out = new StringBuilder();
        busy = true;
        Thread worker = new Thread(() -> {
            try {
                engines.generate(ctx.messages, new TokenListener() {
                    @Override public void onToken(String piece) {
                        out.append(piece);
                        cb.onToken(piece);
                    }

                    @Override public void onDone(String full) {
                        String text = full == null || full.isEmpty() ? out.toString() : full;
                        Message assistant = Message.assistant(text.trim(), active == null ? "" : active.name);
                        if (!assistant.text.isEmpty()) {
                            c.messages.add(assistant);
                            store.save(c);
                            EventBus.publish(EventBus.CONVERSATION, c);
                        }
                        busy = false;
                        cb.onDone(assistant, ctx);
                    }

                    @Override public void onError(String message) {
                        busy = false;
                        cb.onError(message);
                    }
                });
            } catch (RuntimeException e) {
                busy = false;
                Log.error("chat", "turn failed", e);
                cb.onError(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, "ryxo-chat-turn");
        worker.setDaemon(true);
        worker.start();
    }

    private ModelSpec activeModel() {
        return models == null ? null : models.activeSpec();
    }

    private String lastUserText(Conversation c) {
        Message m = c.lastUser();
        return m == null ? "" : m.text;
    }

    /** A remembered fact is one sentence: the rest of the message is not part of it. */
    private static String firstSentence(String s) {
        int cut = s.length();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '.' || ch == '!' || ch == '?' || ch == '\n' || ch == '\u061f' || ch == '\u060c') {
                if (i > 0) { cut = i; break; }
            }
        }
        return s.substring(0, cut).trim();
    }

    /** Explicit memory commands only: Lisa never decides on her own to remember something. */
    /**
     * Turns what the user said into the fact itself: the first sentence, with any instruction to the assistant
     * ("then say hello", "and answer in one line", "قولي إيه رأيك") removed, because that is a request, not a fact.
     */
    public static String extractFact(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) return "";
        String[] sentences = text.split("(?<=[.!?؟])\\s+|\\n+");
        StringBuilder fact = new StringBuilder();
        for (String sentence : sentences) {
            String s = sentence.trim();
            if (s.isEmpty()) continue;
            String lower = s.toLowerCase();
            boolean instruction = lower.startsWith("then ") || lower.startsWith("and then ") || lower.startsWith("now ")
                    || lower.startsWith("say ") || lower.startsWith("reply ") || lower.startsWith("answer ")
                    || lower.startsWith("tell me ") || lower.startsWith("write ") || lower.startsWith("give me ")
                    || s.startsWith("قولي") || s.startsWith("رد ") || s.startsWith("جاوب")
                    || s.startsWith("وبعدين") || s.startsWith("بعدين") || s.startsWith("اعمل");
            if (instruction) continue;
            fact.append(fact.length() == 0 ? "" : " ").append(s);
        }
        String out = fact.toString().trim();
        if (out.isEmpty()) return "";
        if (out.endsWith(".") || out.endsWith("!") || out.endsWith("؟") || out.endsWith("?")) {
            out = out.substring(0, out.length() - 1).trim();
        }
        return out;
    }

    private void rememberIfAsked(Conversation c, String text) {
        String lower = text.toLowerCase();
        String[] markers = {"remember that ", "remember: ", "note that ", "keep in mind that ",
                "افتكر إن ", "افتكر ان ", "افتكر ", "خلي بالك إن ", "خلي بالك ان ", "خلي بالك ", "فاكر إن ", "فاكر ان "};
        for (String marker : markers) {
            int idx = lower.indexOf(marker);
            if (idx >= 0) {
                String fact = extractFact(text.substring(idx + marker.length()).trim());
                if (!fact.isEmpty()) {
                    String category = (lower.contains("باحب") || lower.contains("أحب") || lower.contains("احب")
                            || lower.contains("prefer") || lower.contains("عايز")) ? MemoryStore.PREFERENCE : MemoryStore.FACT;
                    memory.add(fact, category, c.id);
                    c.memoriesWritten++;
                    store.save(c);
                    Log.info("memory", "stored a memory from conversation " + c.id);
                }
                return;
            }
        }
        String[] forget = {"forget ", "انسى ", "امسح من الذاكرة "};
        for (String marker : forget) {
            int idx = lower.indexOf(marker);
            if (idx >= 0) {
                String what = text.substring(idx + marker.length()).trim();
                for (MemoryStore.Item item : memory.relevant(what, 5)) memory.delete(item.id);
                return;
            }
        }
    }
}
