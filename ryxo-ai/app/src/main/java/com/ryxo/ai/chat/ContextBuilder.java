package com.ryxo.ai.chat;

import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.memory.MemoryStore;

import java.util.ArrayList;
import java.util.List;

/**
 * Chooses what the model is allowed to see for one request. The whole history is never sent: the recent turns, the
 * conversation summary, the memories that match and any local sources the user approved all fit inside a budget.
 */
public final class ContextBuilder {

    /** Set once at start-up from the active edition's topic policy; the chat code itself never filters anything. */
    public static volatile String topicPolicy = "";

    /** Looks up what was said in the other conversations. Set at start-up; never reaches the network. */
    public static volatile java.util.function.Function<String, java.util.List<String>> historyLookup;

    /** N-007: the user's own personalisation, in the exact words it adds. Empty when it is switched off. */
    public static volatile String personalBlock = "";

    /** N-007: false when the user turned local context off; memory, earlier conversations and sources are not sent. */
    public static volatile boolean useContext = true;

    public static final class Context {
        public final List<ChatMessage> messages;
        public final int tokens;
        public final List<String> usedMemory;
        public final List<String> usedSources;
        public final boolean usedSummary;

        Context(List<ChatMessage> messages, int tokens, List<String> usedMemory, List<String> usedSources, boolean usedSummary) {
            this.messages = messages;
            this.tokens = tokens;
            this.usedMemory = usedMemory;
            this.usedSources = usedSources;
            this.usedSummary = usedSummary;
        }
    }

    /**
     * The smallest engine in the app carries half a billion parameters, and at that size the persona is not advice,
     * it is a load: a long instruction with several clauses in it sent the small model into a loop of invented
     * syllables instead of an answer. So the persona says the same things in the fewest words, and each rule is a
     * short sentence of its own. The Egyptian-Arabic line is kept as a separate sentence at the end, where the
     * small model follows it, rather than folded into the sentence about which language to answer in.
     */
    public static final String PERSONA =
            "You are Lisa, the local assistant inside RYXO AI. You run on the user's own machine. "
            // The name is pinned in Arabic on purpose: given only "Lisa", a model writing Arabic invents its own
            // spelling, and the voice then reads whatever it invented.
            + "Your name in Arabic is ليزا, always written exactly that way and never ليث, "
            + "ليسا or any other spelling. If the user asks your name, answer ليزا. "
            + "When the male voice is selected the voice is called أليكس, spelled exactly that way. "
            + "Answer in the language the user writes in. Be direct and useful. "
            + "Never invent facts, file contents, numbers or sources. When you do not know something, say so plainly. "
            + "Egyptian Arabic should read the way people speak it, not formal written Arabic.";

    private ContextBuilder() {}

    public static Context build(Conversation c, String userText, int budgetTokens, MemoryStore memory,
                                List<String> kbSnippets, String personaOverride) {
        List<ChatMessage> out = new ArrayList<ChatMessage>();
        StringBuilder system = new StringBuilder(personaOverride == null || personaOverride.isEmpty() ? PERSONA : personaOverride);
        if (topicPolicy != null && !topicPolicy.isEmpty()) system.append("\n\n").append(topicPolicy);
        if (personalBlock != null && !personalBlock.isEmpty()) system.append("\n\n").append(personalBlock);
        List<String> usedMemory = new ArrayList<String>();
        List<String> usedSources = new ArrayList<String>();

        if (useContext && memory != null) {
            List<MemoryStore.Item> hits = memory.relevant(userText, 6);
            if (!hits.isEmpty()) {
                system.append("\n\nWhat the user has told you to remember:\n");
                for (MemoryStore.Item i : hits) {
                    system.append("- ").append(i.text).append("\n");
                    usedMemory.add(i.text);
                }
            }
        }
        if (useContext && kbSnippets != null && !kbSnippets.isEmpty()) {
            system.append("\n\nLocal sources the user approved, quote them when they answer the question:\n");
            for (String s : kbSnippets) {
                system.append(s).append("\n");
                usedSources.add(s);
            }
        }
        if (useContext && historyLookup != null) {
            java.util.List<String> earlier = historyLookup.apply(userText);
            if (earlier != null && !earlier.isEmpty()) {
                system.append("\n\nFrom the user's other conversations on this machine. Use them when they answer "
                        + "the question, and name the conversation you took each one from:\n");
                for (String e : earlier) {
                    system.append("- ").append(e).append("\n");
                    usedSources.add(e);
                }
            }
        }
        boolean usedSummary = false;
        if (useContext && c.summary != null) {
            String text = com.ryxo.ai.core.Json.str(c.summary.get("text"), "");
            if (!text.isEmpty()) {
                system.append("\n\nWhat happened earlier in this conversation:\n").append(text).append("\n");
                usedSummary = true;
            }
        }
        out.add(ChatMessage.system(system.toString()));
        int tokens = Math.max(1, system.length() / 4);

        List<ChatMessage> recent = new ArrayList<ChatMessage>();
        int recentTokens = 0;
        for (int i = c.messages.size() - 1; i >= 0; i--) {
            Message m = c.messages.get(i);
            if (recentTokens + m.tokens > budgetTokens) break;
            recent.add(0, new ChatMessage(m.role, m.text, m.imagePath));
            recentTokens += m.tokens;
        }
        out.addAll(recent);
        tokens += recentTokens;
        return new Context(out, tokens, usedMemory, usedSources, usedSummary);
    }
}
