package com.ryxo.ai.chat;

import com.ryxo.ai.core.EventBus;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.engine.ChatMessage;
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
    /** True from a Stop press until the next turn starts: a stopped answer is not an empty answer to ask again. */
    private volatile boolean stopped;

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

    /**
     * Takes one question from the person, or refuses it before it touches anything.
     *
     * The refusal used to happen later, inside run(), after the question had already been appended to the conversation
     * and saved - so a question typed while an answer was in flight became an unanswered bubble in the transcript and
     * the person was told nothing. The guard is first now, and false means nothing was taken: the caller keeps the
     * words and shows the reason.
     */
    public boolean send(Conversation c, String text, Stream cb) {
        if (text == null || text.trim().isEmpty()) return false;
        if (busy) {
            cb.onError(com.ryxo.ai.chat.Persona.t("busy"));
            return false;
        }
        Message user = Message.user(text.trim());
        c.messages.add(user);
        store.save(c);
        rememberIfAsked(c, text.trim());
        if (c.title == null || c.title.isEmpty() || com.ryxo.ai.chat.ConversationNaming.needsRenaming(c)) {
            c.title = com.ryxo.ai.chat.ConversationNaming.name(c);
            store.save(c);
        }
        run(c, cb);
        return true;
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

    public void stop() { stopped = true; engines.cancel(); }

    private void run(Conversation c, Stream cb) {
        if (busy) {
            cb.onError(com.ryxo.ai.chat.Persona.t("busy"));
            return;
        }
        stopped = false;
        final ModelSpec active = activeModel();
        int budget = Math.max(512, settings.getInt("models.contextTokens", 4096) - settings.getInt("models.maxTokens", 512));
        final ContextBuilder.Context ctx = ContextBuilder.build(c, lastUserText(c), budget, memory,
                knowledgeSnippets == null ? new ArrayList<String>() : knowledgeSnippets.get(), null);
        busy = true;
        Thread worker = new Thread(() -> {
            try {
                ask(c, active, ctx, cb, 1);
            } catch (RuntimeException e) {
                busy = false;
                Log.error("chat", "turn failed", e);
                cb.onError(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, "ryxo-chat-turn");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * One ask, and what to do when the model comes back with nothing.
     *
     * Nothing is a real answer a model gives: it can produce only whitespace, or a pair of code fences with nothing
     * between them, or be stopped on its first token by the stop sequences the request carries. The screen showed an
     * empty bubble for that - the log counted the characters before trimming, so it said 21 while the person saw
     * nothing. So an empty answer is asked once more, the identical request; if the second one is empty too, the
     * bubble says so in one plain sentence and that sentence is saved, so the transcript never holds an empty bubble
     * and the log and the screen agree.
     *
     * The retry is the same mechanism the language check will use: one more ask, no loop, and every retry writes a
     * line to the log so the count is a fact rather than an impression.
     */
    private void ask(Conversation c, ModelSpec active, ContextBuilder.Context ctx, Stream cb, int attempt) {
        final StringBuilder out = new StringBuilder();
        engines.generate(ctx.messages, new TokenListener() {
            @Override public void onToken(String piece) {
                out.append(piece);
                cb.onToken(piece);
            }

            @Override public void onDone(String full) {
                String answer = full == null || full.isEmpty() ? out.toString() : full;
                if (stopped) {
                    // The person pressed Stop. Nothing is asked again, and an answer that never started leaves no
                    // empty bubble behind: the pending bubble goes away and no message is saved.
                    busy = false;
                    if (answer.trim().isEmpty()) cb.onError("");
                    else finish(c, active, ctx, cb, answer);
                    return;
                }
                // The language net: a single sentence in the instructions held English in every captured answer, but
                // the same sentence once produced a Russian answer, so a wrong script is asked for once more with a
                // single sentence naming one language. A deliberate cancel never reaches here, and an answer with no
                // letters in it - a bare number - is not a wrong language.
                String language = languageProblem(lastUserText(c), answer);
                if (!isEmptyAnswer(full, out.toString()) && attempt == 1 && !language.isEmpty()) {
                    Log.info("chat", "retry kind=language (" + language + "): asking once more (conversation "
                            + c.id + ")");
                    ask(c, active, onlyLanguage(ctx, scriptOf(lastUserText(c))), cb, 2);
                    return;
                }
                if (isEmptyAnswer(full, out.toString())) {
                    if (attempt == 1) {
                        Log.info("chat", "retry kind=empty: the model returned nothing, asking once more (conversation " + c.id + ")");
                        ask(c, active, ctx, cb, 2);
                        return;
                    }
                    Log.warn("chat", "the model returned nothing twice; the bubble says so (conversation " + c.id + ")");
                    answer = com.ryxo.ai.core.I18n.t("chat.modelStopped");
                }
                finish(c, active, ctx, cb, answer);
            }

            @Override public void onError(String message) {
                // An answer that had already started is kept, not thrown away: the person was reading it, and text
                // that vanishes is worse than text that stops. The bubble says it stopped, and the log says how much
                // of it was kept, so a short answer can be explained from the log alone.
                String partial = out.toString().trim();
                busy = false;
                if (partial.isEmpty()) {
                    cb.onError(message);
                    return;
                }
                if (stopped) {
                    Log.info("chat", "stopped by the person after " + partial.length() + " characters (conversation "
                            + c.id + ")");
                    finish(c, active, ctx, cb, partial);
                    return;
                }
                Log.info("chat", "stream ended early, kept " + partial.length() + " characters (conversation "
                        + c.id + "): " + message);
                finish(c, active, ctx, cb, keptPartial(partial));
            }
        });
    }

    /** The script a text is written in: "ar", "latin", or "" when it has no letters at all (a bare number). */
    public static String scriptOf(String text) {
        if (text == null) return "";
        int arabic = 0;
        int latin = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '\u0600' && ch <= '\u06FF') arabic++;
            else if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) latin++;
        }
        if (arabic == 0 && latin == 0) return "";
        return arabic >= latin ? "ar" : "latin";
    }

    /**
     * The words an English sentence cannot avoid: articles, pronouns, prepositions, the commonest verbs and
     * conjunctions. An answer written in Latin letters but not in English uses almost none of them.
     */
    private static final java.util.Set<String> ENGLISH_FUNCTION_WORDS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "the", "is", "of", "and", "to", "in", "that", "it", "for", "with", "as", "was", "on", "are", "be",
            "this", "have", "or", "by", "not", "from", "at", "but", "they", "you", "we", "his", "her", "which",
            "what", "when", "there", "their", "one", "all", "has", "can", "will", "would", "about", "into", "more",
            "than", "other", "some", "such", "its", "also", "been", "these", "those", "if", "then", "so", "no"));

    /**
     * Fewer words than this in an answer and the share means nothing. Fifteen rather than eight so that a legitimate
     * English answer which is a list of names - "Cairo, Giza, Helwan, Shubra, Nasr City, Maadi, Zamalek" - is never
     * judged at all, while every wandering paragraph in the record is far longer.
     */
    static final int ENGLISH_JUDGE_MIN_WORDS = 15;

    /**
     * Below this share of English function words, a Latin-script answer to an English question is not English.
     *
     * Measured on the fourteen recorded paragraphs: the eleven clean ones run from 0.325 to 0.412, the Arabizi one is
     * 0.000, and the two Arabic-opening ones are 0.190 and 0.258 - they are caught by the start rule instead. A floor
     * of 0.15 leaves 0.175 of daylight under the cleanest clean answer and 0.15 above the Arabizi one.
     */
    public static final double ENGLISH_FLOOR = 0.15;

    /** A question is short by nature - "write a paragraph about Cairo" is five words - so it is judged sooner. */
    static final int ENGLISH_QUESTION_MIN_WORDS = 3;

    /** The share of its words that are English function words; -1 when the text is too short to judge. */
    public static double englishFunctionShare(String text) {
        return englishFunctionShare(text, ENGLISH_JUDGE_MIN_WORDS);
    }

    public static double englishFunctionShare(String text, int minWords) {
        if (text == null) return -1;
        int words = 0;
        int function = 0;
        for (String raw : text.toLowerCase().split("[^\\p{L}]+")) {
            if (raw.length() < 2) continue;
            words++;
            if (ENGLISH_FUNCTION_WORDS.contains(raw)) function++;
        }
        if (words < minWords) return -1;
        return (double) function / words;
    }

    /**
     * Whether an answer written in Latin letters is not actually English.
     *
     * The script check cannot see this case at all: a question in English answered in Arabizi is Latin to Latin, so
     * every script rule passes it. What gives it away is that almost none of the words are English ones.
     *
     * The question has to be judged English by the same measure, not merely Latin-script: someone who writes in
     * Arabizi is entitled to an Arabizi answer, and firing there would be the check arguing with its own user.
     */
    public static boolean latinButNotEnglish(String question, String answer, double floor) {
        if (!"latin".equals(scriptOf(question)) || !"latin".equals(scriptOf(answer))) return false;
        double asked = englishFunctionShare(question, ENGLISH_QUESTION_MIN_WORDS);
        if (asked < 0 || asked < floor) return false;
        double said = englishFunctionShare(answer);
        return said >= 0 && said < floor;
    }

    /** How many letters at the start of an answer decide the language it opened in. */
    static final int OPENING_LETTERS = 40;

    /** How many letters in a row in a third script make an answer wander. */
    static final int THIRD_SCRIPT_RUN = 20;

    /**
     * The script the answer opened in, from its first letters.
     *
     * The whole-answer count could not see the failure that actually happens: an answer that starts in Arabic to an
     * English question, breaks into Chinese, and ends with English sentences. Pooling the whole answer made that a
     * coin toss on which script had more letters, and Chinese was not counted at all. Where a language appears is the
     * thing that matters, so the opening is judged on its own.
     */
    public static String openingScriptOf(String text) {
        if (text == null) return "";
        int arabic = 0;
        int latin = 0;
        int counted = 0;
        for (int i = 0; i < text.length() && counted < OPENING_LETTERS; i++) {
            char ch = text.charAt(i);
            if (ch >= '\u0600' && ch <= '\u06FF') { arabic++; counted++; }
            else if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) { latin++; counted++; }
        }
        if (arabic == 0 && latin == 0) return "";
        return arabic >= latin ? "ar" : "latin";
    }

    /**
     * Whether the answer wanders into a script that is neither Arabic nor Latin - Chinese, Cyrillic, anything else.
     *
     * Nothing else in the app can produce those letters, and a run of them in the middle of an answer is the shape
     * that was captured: six lines of Arabic, then Chinese, then English.
     */
    public static boolean hasThirdScriptRun(String text) {
        if (text == null) return false;
        int run = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            boolean arabic = ch >= '\u0600' && ch <= '\u06FF';
            boolean latin = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
            if (Character.isLetter(ch) && !arabic && !latin) {
                if (++run >= THIRD_SCRIPT_RUN) return true;
            } else if (arabic || latin) {
                // Punctuation, spaces and digits do not break a stretch of Chinese; a return to Arabic or Latin does,
                // because that is the answer coming back to a language the person asked in.
                run = 0;
            }
        }
        return false;
    }

    /**
     * Whether the answer came back in a different language from the question.
     *
     * Two conditions, both cheap: the answer did not open in the question's script, or it wandered into a third
     * script somewhere. Nothing is claimed when either side has no letters: "42" is not an English answer or an
     * Arabic one, and asking again because a number has no letters would double every bare number the model gives.
     */
    public static boolean wrongLanguage(String question, String answer) {
        return !languageProblem(question, answer).isEmpty();
    }

    /**
     * What is wrong with the answer's language, named so a count can be kept: "start", "third-script", "not-english",
     * or empty when there is nothing to say. One method, so the retry has one trigger and the log one vocabulary.
     */
    public static String languageProblem(String question, String answer) {
        if (question == null || answer == null) return "";
        String q = scriptOf(question);
        if (!q.isEmpty()) {
            String opening = openingScriptOf(answer);
            if (!opening.isEmpty() && !opening.equals(q)) return "start";
            if (hasThirdScriptRun(answer)) return "third-script";
        }
        if (latinButNotEnglish(question, answer, ENGLISH_FLOOR)) return "not-english";
        return "";
    }

    /** The same context with one sentence added to the instructions, naming the one language to answer in. */
    private ContextBuilder.Context onlyLanguage(ContextBuilder.Context ctx, String script) {
        String line = "ar".equals(script)
                ? "\n\nReply only in Arabic."
                : "\n\nReply only in English.";
        List<ChatMessage> messages = new ArrayList<ChatMessage>(ctx.messages);
        if (!messages.isEmpty() && "system".equals(messages.get(0).role)) {
            messages.set(0, ChatMessage.system(messages.get(0).content + line));
        } else {
            messages.add(0, ChatMessage.system(line.trim()));
        }
        return new ContextBuilder.Context(messages, ctx.tokens, ctx.usedMemory, ctx.usedSources, ctx.usedSummary);
    }

    /** Saves the answer and hands it to the screen, which is the one place a turn ends. */
    private void finish(Conversation c, ModelSpec active, ContextBuilder.Context ctx, Stream cb, String text) {
        Message assistant = Message.assistant(text.trim(), active == null ? "" : active.name);
        c.messages.add(assistant);
        store.save(c);
        EventBus.publish(EventBus.CONVERSATION, c);
        busy = false;
        cb.onDone(assistant, ctx);
    }

    /**
     * What to do with an answer the stream ended in the middle of: keep it and say it stopped, or null when nothing
     * arrived and the failure itself is the message.
     */
    public static String keptPartial(String partial) {
        String p = partial == null ? "" : partial.trim();
        return p.isEmpty() ? null : p + "\n\n" + com.ryxo.ai.core.I18n.t("chat.cutShort");
    }

    /**
     * Whether the model's reply has nothing in it that a bubble can show.
     *
     * Three shapes look like an answer and draw nothing: nothing at all, whitespace only, and code fences with nothing
     * between them - the bubble splits on the fences and finds no text. The stop sequences the request carries can
     * produce the first of those on their own, by ending an answer on its first token, which is why this is checked
     * rather than assumed.
     */
    public static boolean isEmptyAnswer(String full, String streamed) {
        String text = full == null || full.isEmpty() ? streamed : full;
        if (text == null) return true;
        String t = text.trim();
        if (t.isEmpty()) return true;
        return t.replace("```", "").trim().isEmpty();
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
