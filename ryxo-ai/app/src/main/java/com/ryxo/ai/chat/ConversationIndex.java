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

    /** The same, leaving one conversation out: the one being answered can never be its own source. */
    public List<Hit> search(String query, int max, String exceptConversationId) {
        List<String> terms = terms(query);
        List<Conversation> all = store.list(true);
        List<Hit> hits = new ArrayList<Hit>();
        if (terms.isEmpty()) return hits;
        int rank = 0;
        for (Conversation c : all) {
            if (exceptConversationId != null && !exceptConversationId.isEmpty() && exceptConversationId.equals(c.id)) continue;
            rank++;
            double recency = 1.0 / (1.0 + 0.05 * rank);
            double titleScore = 0;
            String title = c.displayTitle().toLowerCase();
            for (String t : terms) if (title.contains(t)) titleScore += 3;
            double best = 0;
            String bestText = null;
            for (Message m : c.messages) {
                if (m.text == null) continue;
                String lower = m.text.toLowerCase();
                double s = 0;
                for (String t : terms) if (lower.contains(t)) s += 1;
                if (s > best) {
                    best = s;
                    bestText = m.text;
                }
            }
            double score = titleScore + best + (best > 0 ? recency : 0);
            if (score <= 0) continue;
            String snippet = snippetAround(bestText == null ? c.displayTitle() : bestText, terms);
            hits.add(new Hit(c.id, c.displayTitle(), shortDate(c.updated), snippet, score));
        }
        hits.sort(Comparator.comparingDouble((Hit h) -> h.score).reversed());
        return hits.size() > max ? new ArrayList<Hit>(hits.subList(0, max)) : hits;
    }

    /** The same list, ready to be quoted into the instructions sent with a conversation. */
    public List<String> recall(String query, int max) {
        return recall(query, max, "");
    }

    public List<String> recall(String query, int max, String exceptConversationId) {
        List<String> out = new ArrayList<String>();
        for (Hit h : search(query, max, exceptConversationId)) out.add(h.citation());
        return out;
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
