package com.ryxo.ai.voice;

import java.util.List;
import java.util.Locale;

/**
 * The wake word: what was said, which phrase woke it, and the command that followed.
 *
 * Matching is plain text over the transcript the recogniser produced, and a phrase only counts when it stands as
 * words of its own, so "hey lisa" inside "they lisa" is not a wake. The phrase is returned as it was matched rather
 * than as it was configured, so the caller can say which persona was addressed and still see what was actually said.
 */
public final class WakeWord {

    /** One wake: the phrase that matched, the command after it, and where in the sentence it was found. */
    public static final class Hit {
        public final String phrase;
        public final String command;
        public final int at;

        Hit(String phrase, String command, int at) {
            this.phrase = phrase;
            this.command = command;
            this.at = at;
        }

        @Override public String toString() { return phrase + " -> " + command; }
    }

    private WakeWord() { }

    /** Lower case, punctuation turned into spaces, runs of spaces collapsed. */
    public static String normalise(String text) {
        if (text == null) return "";
        String t = text.toLowerCase(Locale.ROOT);
        t = t.replaceAll("[\\p{Punct}\u060C\u061B\u061F\u00AB\u00BB]", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    /**
     * The first phrase that appears in the transcript, with everything after it as the command, or null when no
     * phrase was said. The command is empty when the sentence ended on the wake word itself.
     */
    public static Hit match(String transcript, List<String> phrases) {
        String text = normalise(transcript);
        if (text.isEmpty() || phrases == null) return null;
        String padded = " " + text + " ";
        Hit best = null;
        for (String raw : phrases) {
            String phrase = normalise(raw);
            if (phrase.isEmpty()) continue;
            int at = padded.indexOf(" " + phrase + " ");
            if (at < 0) continue;
            // The earliest phrase in the sentence wins, so a later word cannot steal a wake that already happened.
            // Two phrases that start in the same place are settled by length: "lisa lisa" is the wake, not "lisa"
            // with the second half of it left over as the command.
            if (best == null || at < best.at || (at == best.at && phrase.length() > best.phrase.length())) {
                String command = padded.substring(at + phrase.length() + 2).trim();
                best = new Hit(phrase, command, at);
            }
        }
        return best;
    }
}
