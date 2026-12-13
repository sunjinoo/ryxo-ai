package com.ryxo.ai.chat;

import com.ryxo.ai.core.Util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds what was said in the other conversations, on this machine only.
 *
 * The user can ask about a conversation by name, by topic or roughly by when it happened. This scans every stored
 * conversation, scores it against the words of the question, prefers recent ones, and returns short quoted passages
 * that name the conversation they came from so the answer can say where it learned it.
 */
public final class ConversationIndex {

    public static final class Hit {
        public final String conversationId;
        public final String title;
        public final String when;
        public final String snippet;
        public final double score;

        Hit(String conversationId, String title, String when, String snippet, double score) {
            this.conversationId = conversationId;
            this.title = title;
            this.when = when;
            this.snippet = snippet;
            this.score = score;
        }

        public String citation() {
            return "From the conversation \"" + title + "\" (" + when + "): \"" + snippet + "\"";
        }
    }

    private static final Set<String> STOP = new HashSet<String>(Arrays.asList(
            "the", "and", "that", "this", "with", "what", "when", "where", "have", "from", "about", "were", "was",
            "you", "your", "our", "for", "not", "but", "did", "does", "how", "why", "who", "any", "can", "all",
            "في", "من", "على", "عن", "اللي", "إلى", "الى", "كان", "كانت", "هو", "هي", "ده", "دي", "انا", "أنا",
            "كنت", "قلت", "قول", "كلام", "اتكلمنا", "تكلمنا", "بتاع", "عشان", "علشان", "ايه", "إيه"));

    private final ConversationStore store;

    public ConversationIndex(ConversationStore store) {
        this.store = store;
    }

    public static List<String> terms(String query) {
        List<String> out = new ArrayList<String>();
        if (query == null) return out;
        for (String raw : query.toLowerCase().split("[^\\p{L}\\p{N}_]+")) {
            String t = raw.trim();
            if (t.length() < 3 || STOP.contains(t)) continue;
            if (!out.contains(t)) out.add(t);
        }
        return out;
    }

    /** Best passages for a question, most relevant first. Empty when nothing in the history matches. */
    public List<Hit> search(String query, int max) {
        return search(query, max, "");
    }

    /**
     * Best passages for a question, most relevant first. Empty when nothing in the history matches.
     *
     * A conversation is offered as a source only when the match is evidence. Two things were wrong before: a term
     * matched inside a longer word ("book" inside "booked"), which is an accident of letters rather than meaning, and
     * a single common word was enough to inject a passage, which a small model will then try to use. Words are now
     * compared on their boundaries, and one term has to be distinctive on this machine to count on its own.
     */
    public List<Hit> search(String query, int max, String exceptConversationId) {
        List<String> terms = terms(query);
        List<Hit> hits = new ArrayList<Hit>();
        if (terms.isEmpty()) return hits;
        List<Conversation> all = new ArrayList<Conversation>();
        for (Conversation c : store.list(true)) {
            if (exceptConversationId != null && !exceptConversationId.isEmpty() && exceptConversationId.equals(c.id)) continue;
            all.add(c);
        }
        if (all.isEmpty()) return hits;
        int rank = 0;
        for (Conversation c : all) {
            rank++;
            double recency = 1.0 / (1.0 + 0.05 * rank);
            List<String> matched = new ArrayList<String>();
            for (String t : terms) if (matches(c, t)) matched.add(t);
            if (matched.isEmpty()) continue;
            if (!isEvidence(matched)) continue;
            double titleScore = 0;
            String title = c.displayTitle().toLowerCase();
            for (String t : matched) if (matchesWord(title, t)) titleScore += 3;
            double score = titleScore + matched.size() + recency;
            // A source has to be an answer. Choosing the best-matching message handed the model the question back,
            // because the question is the message that contains the question, and a 7B shown a quoted duplicate of
            // the question it is about to answer continues the transcript instead of answering. So the snippet is the
            // assistant's reply that followed the matched question, and a conversation that has not been answered yet
            // is not a source at all.
            String answer = answerAfter(c, matched);
            if (answer == null) continue;
            String snippet = snippetAround(answer, matched);
            hits.add(new Hit(c.id, c.displayTitle(), shortDate(c.updated), snippet, score));
        }
        hits.sort(Comparator.comparingDouble((Hit h) -> h.score).reversed());
        return hits.size() > max ? new ArrayList<Hit>(hits.subList(0, max)) : hits;
    }

    /** The same list, ready to be quoted into the instructions sent with a conversation. */
    public List<String> recall(String query, int max) {
        return recall(query, max, "");
    }

    /** The same, leaving one conversation out: the one being answered can never be its own source. */
    public List<String> recall(String query, int max, String exceptConversationId) {
        List<String> out = new ArrayList<String>();
        for (Hit h : search(query, max, exceptConversationId)) out.add(h.citation());
        return out;
    }

    /**
     * Whether the words that matched are evidence, rather than one word that happens to be common.
     *
     * Two distinct terms are the bar. One term is not evidence on its own, however rare it looks: rarity on a machine
     * with six conversations is not rarity on a machine with six hundred, and a rule that leans on it behaves one way
     * for a new user and another way after a month. A missed passage means the model answers from what it knows; a
     * passage injected on a single common word is text the model will try to use for a question it does not answer.
     */
    static boolean isEvidence(List<String> matched) {
        return matched.size() >= 2;
    }

    /**
     * The assistant message that follows the first question matching one of the terms, or null when there is none.
     *
     * This is the rule that makes a source worth reading: a question on its own is not knowledge, and an answer is
     * only about the question it replied to.
     */
    public static String answerAfter(Conversation c, List<String> terms) {
        boolean asked = false;
        for (Message m : c.messages) {
            if (m.text == null) continue;
            if ("user".equals(m.role)) {
                for (String t : terms) {
                    if (matchesWord(m.text.toLowerCase(), t)) { asked = true; break; }
                }
            } else if (asked) {
                return m.text;
            }
        }
        // The answer itself can be the message that matched, when the question did not use the same words ("which
        // hotel are we staying in" against an answer about the Cecil hotel). An answer is still an answer.
        for (Message m : c.messages) {
            if (m.text == null || !"assistant".equals(m.role)) continue;
            for (String t : terms) {
                if (matchesWord(m.text.toLowerCase(), t)) return m.text;
            }
        }
        return null;
    }

    /** Whether any word of the text matches the term on its boundaries. */
    static boolean matches(Conversation c, String term) {
        if (matchesWord(c.displayTitle().toLowerCase(), term)) return true;
        for (Message m : c.messages) {
            if (m.text != null && matchesWord(m.text.toLowerCase(), term)) return true;
        }
        return false;
    }

    /**
     * Whether the term appears in the text as a word of its own.
     *
     * Comparing whole words is the point: "book" is not in "booked", and "time" is not in "times". Two kinds of ending
     * are allowed because they are the same word with a plural or a possessive, and in Arabic a prefix or a suffix is
     * the same word with a particle attached: "تقرير" is in "التقرير", and "كتاب" is in "كتابه".
     */
    public static boolean matchesWord(String text, String term) {
        String t = normalize(term);
        if (t.isEmpty()) return false;
        for (String word : text.split("[^\\p{L}\\p{N}_]+")) {
            if (word.isEmpty()) continue;
            String w = normalize(word);
            if (w.equals(t)) return true;
            for (String suffix : ENGLISH_SUFFIXES) {
                if (w.length() > suffix.length() && w.equals(t + suffix)) return true;
            }
            for (String prefix : ARABIC_PREFIXES) {
                if (w.length() > prefix.length() && w.equals(prefix + t)) return true;
                for (String suffix : ARABIC_SUFFIXES) {
                    if (w.length() > prefix.length() + suffix.length() && w.equals(prefix + t + suffix)) return true;
                }
            }
            for (String suffix : ARABIC_SUFFIXES) {
                if (w.length() > suffix.length() && w.equals(t + suffix)) return true;
            }
        }
        return false;
    }

    /** Plural and possessive only: a verb ending is a different word, which is why "booked" is not "book". */
    private static final String[] ENGLISH_SUFFIXES = {"s", "es", "'s"};

    /** The particles Arabic attaches to the front of a word: the article, and the one-letter conjunctions. */
    private static final String[] ARABIC_PREFIXES = {"ال", "وال", "بال", "كال", "ول", "فل", "و", "ف", "ب", "ك", "ل"};

    /** The pronouns and plurals Arabic attaches to the end of a word. */
    private static final String[] ARABIC_SUFFIXES = {"ها", "هم", "هن", "نا", "كم", "ات", "ون", "ين", "ه", "ك", "ي"};

    /** Lower case, Arabic letters folded to one form, and the marks that are not letters removed. */
    static String normalize(String word) {
        StringBuilder b = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) {
            char ch = word.charAt(i);
            if (ch >= '\u064B' && ch <= '\u0652') continue;          // short vowels and shadda
            if (ch == '\u0640') continue;                              // tatweel
            if (ch == '\u0623' || ch == '\u0625' || ch == '\u0622') ch = '\u0627';  // alef forms
            if (ch == '\u0649') ch = '\u064A';                        // alef maqsura
            if (ch == '\u0629') ch = '\u0647';                        // taa marbuta
            b.append(Character.toLowerCase(ch));
        }
        return b.toString();
    }

    private static String snippetAround(String text, List<String> terms) {
        String lower = text.toLowerCase();
        int at = -1;
        for (String t : terms) {
            int i = lower.indexOf(t);
            if (i >= 0 && (at < 0 || i < at)) at = i;
        }
        if (at < 0) at = 0;
        int from = Math.max(0, at - 120);
        int to = Math.min(text.length(), from + 260);
        String piece = text.substring(from, to).replace('\n', ' ').trim();
        return (from > 0 ? "..." : "") + piece + (to < text.length() ? "..." : "");
    }

    private static String shortDate(String iso) {
        return iso == null || iso.length() < 10 ? "" : iso.substring(0, 10);
    }
}
