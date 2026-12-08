package com.ryxo.ai.chat;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.TokenListener;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The end-of-conversation summary: what the conversation was about, and how it looked from inside - how many turns,
 * how many tokens, which model, how long it ran, what tools ran, what was written to memory.
 *
 * The prose comes from the model when the model is running. When it is not, the summary is a plain extract of the
 * conversation and says so, rather than pretending a model wrote it.
 */
public final class ConversationSummarizer {

    private ConversationSummarizer() {}

    public static Map<String, Object> summarize(Conversation c, EngineManager engines, String modelName) {
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("generatedAt", Util.nowIso());

        Map<String, Object> inside = new LinkedHashMap<String, Object>();
        inside.put("messages", c.messages.size());
        inside.put("fromUser", c.countRole("user"));
        inside.put("fromLisa", c.countRole("assistant"));
        inside.put("tokens", c.totalTokens());
        inside.put("model", modelName == null || modelName.isEmpty() ? "none" : modelName);
        inside.put("started", c.created);
        inside.put("updated", c.updated);
        try {
            long seconds = Duration.between(Instant.parse(c.created), Instant.parse(c.updated)).getSeconds();
            inside.put("durationSeconds", Math.max(0, seconds));
        } catch (RuntimeException e) {
            inside.put("durationSeconds", 0);
        }
        List<Object> tools = new ArrayList<Object>();
        if (c.summary != null) {
            for (Object o : Json.arr(c.summary.get("inside") instanceof Map
                    ? Json.obj(c.summary.get("inside")).get("toolsUsed") : null)) tools.add(o);
        }
        inside.put("toolsUsed", tools);
        inside.put("memoriesWritten", c.memoriesWritten);
        summary.put("inside", inside);

        String prose = "";
        boolean byModel = false;
        if (engines != null && engines.state() == EngineManager.State.READY) {
            prose = askModel(c, engines);
            byModel = !prose.isEmpty();
        }
        if (prose.isEmpty()) {
            prose = extract(c);
        }
        summary.put("text", prose);
        summary.put("byModel", byModel);
        summary.put("note", byModel
                ? "Written by " + (modelName == null ? "the active model" : modelName) + " from this conversation only."
                : "Written without a model: the model was not running, so this is a plain extract of what was said.");
        return summary;
    }

    private static String askModel(Conversation c, EngineManager engines) {
        List<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(ChatMessage.system("You summarise a finished conversation for its owner. Reply with a short "
                + "paragraph on what the conversation was about, then up to four bullet points: what was decided, "
                + "what is still open, and anything the owner should remember. No preamble, no praise."));
        StringBuilder transcript = new StringBuilder();
        int budget = 6000;
        for (Message m : c.messages) {
            String line = ("user".equals(m.role) ? "User: " : "Lisa: ") + m.text + "\n";
            if (transcript.length() + line.length() > budget) break;
            transcript.append(line);
        }
        messages.add(ChatMessage.user(transcript.toString()));
        final StringBuilder out = new StringBuilder();
        CountDownLatch done = new CountDownLatch(1);
        engines.generate(messages, new TokenListener() {
            @Override public void onToken(String piece) { out.append(piece); }
            @Override public void onDone(String full) { done.countDown(); }
            @Override public void onError(String message) { Log.warn("chat", "summary failed: " + message); done.countDown(); }
        });
        try {
            done.await(180, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return out.toString().trim();
    }

    private static String extract(Conversation c) {
        StringBuilder sb = new StringBuilder();
        List<String> questions = new ArrayList<String>();
        for (Message m : c.messages) {
            if ("user".equals(m.role)) questions.add(Util.ellipsis(m.text, 120));
        }
        sb.append("This conversation had ").append(c.messages.size()).append(" messages (")
                .append(c.countRole("user")).append(" from you, ").append(c.countRole("assistant"))
                .append(" from Lisa) and about ").append(c.totalTokens()).append(" tokens.\n");
        if (!questions.isEmpty()) {
            sb.append("\nWhat you asked:\n");
            for (int i = 0; i < Math.min(6, questions.size()); i++) sb.append("- ").append(questions.get(i)).append("\n");
        }
        Message last = c.lastAssistant();
        if (last != null) sb.append("\nWhere it ended: ").append(Util.ellipsis(last.text, 220)).append("\n");
        return sb.toString().trim();
    }
}
