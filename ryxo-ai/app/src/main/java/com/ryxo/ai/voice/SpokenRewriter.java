package com.ryxo.ai.voice;

import com.ryxo.ai.core.Log;
import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.TokenListener;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Rewrites a sentence into the way it is spoken, using the local model the application already runs.
 *
 * The point is not to spell words by hand. Egyptian Arabic is written the way people type it, and a speech model
 * reads letters it was not trained on as words, so the sentence has to be put back into spoken form before synthesis.
 * A small fixed lexicon cannot cover sentences the model itself writes, which is why the model does the rewriting.
 *
 * Every failure returns the original text. Silence would be worse than a badly pronounced sentence.
 */
public final class SpokenRewriter implements SpokenText.Rewriter {

    private static final String PROMPT =
            "Rewrite the user's Arabic sentence exactly as an Egyptian says it out loud, so that a speech model reads "
            + "words rather than letters. Keep the meaning and roughly the length. Do not translate, do not explain, "
            + "do not add or remove information. Answer with the rewritten sentence only: no quotes, no notes, no "
            + "label. If the sentence is not Arabic, answer with it unchanged.";

    private final EngineManager engines;
    private final long timeoutSeconds;

    public SpokenRewriter(EngineManager engines) {
        this(engines, 45);
    }

    public SpokenRewriter(EngineManager engines, long timeoutSeconds) {
        this.engines = engines;
        this.timeoutSeconds = timeoutSeconds;
    }

    @Override
    public String rewrite(String text) throws Exception {
        if (engines == null || !engines.ready()) return text;
        StringBuilder out = new StringBuilder();
        CountDownLatch done = new CountDownLatch(1);
        engines.generate(List.of(ChatMessage.system(PROMPT), ChatMessage.user(text)), new TokenListener() {
            @Override public void onToken(String piece) { }
            @Override public void onDone(String full) { out.append(full); done.countDown(); }
            @Override public void onError(String message) { done.countDown(); }
        });
        if (!done.await(timeoutSeconds, TimeUnit.SECONDS)) {
            Log.warn("voice", "rewrite timed out after " + timeoutSeconds + "s, original kept");
            return text;
        }
        return tidy(out.toString(), text);
    }

    /** Takes the sentence out of whatever wrapping the model put around it, and never returns nothing. */
    static String tidy(String answer, String original) {
        String s = answer == null ? "" : answer.trim();
        if (s.isEmpty()) return original;
        int nl = s.indexOf('\n');
        if (nl > 0) s = s.substring(0, nl).trim();
        if (s.length() > 1 && (s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("\u00ab") && s.endsWith("\u00bb"))) {
            s = s.substring(1, s.length() - 1).trim();
        }
        if (s.startsWith("- ")) s = s.substring(2).trim();
        return s.isEmpty() ? original : s;
    }
}
