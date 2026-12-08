package com.ryxo.ai.kb;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Util;

import java.util.ArrayList;
import java.util.List;

/**
 * What the knowledge page says when it answers from indexed files, and how it shows where the answer came from.
 *
 * <p>The rule enforced here: every passage handed to the model is labelled with its citation, the answer is asked to
 * repeat that label, and the page lists only the labels that actually appear in the answer. An answer that names no
 * passage is shown with a plain warning instead of being presented as sourced. The knowledge page's own subtitle
 * promises that answers quote the file and the passage they came from; this class is what makes that true rather than
 * decorative.
 */
public final class GroundedAnswer {

    private GroundedAnswer() {}

    /** The passages given to the model, one per line, each preceded by the label the answer must repeat. */
    public static String sources(List<KnowledgeBase.Hit> hits) {
        StringBuilder b = new StringBuilder();
        for (KnowledgeBase.Hit h : hits) {
            if (b.length() > 0) b.append('\n');
            b.append('[').append(h.citation()).append("] ").append(h.passage.text.replace('\n', ' ').trim());
        }
        return b.toString();
    }

    /**
     * The instruction the model gets, with the shape of an answer spelled out: the fact in plain words first, then the
     * label of the passage it came from. A label on its own is not an answer, and the page rejects one that is.
     */
    public static String instruction(List<KnowledgeBase.Hit> hits) {
        return rules() + " For example: " + example(hits);
    }

    /** The rule on its own, without the example, which is what the echo guard compares an answer against. */
    public static String rules() {
        return "You answer only from the passages in the user's message. Reply with one sentence in plain words taken "
                + "from a passage, then that passage's label in square brackets. Never repeat these instructions, "
                + "never explain yourself, and never answer with a label alone.";
    }

    /** One worked example in the shape an answer has to take, so the shape is shown rather than described. */
    public static String example(List<KnowledgeBase.Hit> hits) {
        String label = hits.isEmpty() ? "[notes.txt #1]" : "[" + hits.get(0).citation() + "]";
        return "The shop opens at seven in the morning " + label + ".";
    }

    /**
     * The question under the passages, ending on an answer cue. The instruction stays in the system message and the
     * example stays out of this one, because a small model echoes what it is shown here instead of answering.
     */
    public static String prompt(String question, List<KnowledgeBase.Hit> hits) {
        return sources(hits) + "\n\nQuestion: " + question + "\nAnswer:";
    }

    /**
     * True when the reply repeats the instruction instead of answering it. The small model on this machine does that
     * when it has nothing to say, and a page that showed the instructions back as an answer would be worse than blank.
     */
    public static boolean echoed(String answer, String instruction) {
        if (answer == null || instruction == null) return false;
        String[] words = flat(instruction).split(" ");
        String reply = flat(answer);
        for (int i = 0; i + 5 <= words.length; i++) {
            StringBuilder run = new StringBuilder();
            for (int j = 0; j < 5; j++) {
                String w = words[i + j].replaceAll("[\\p{Punct}]", "");
                if (w.isEmpty()) { run.setLength(0); break; }
                if (j > 0) run.append(' ');
                run.append(w);
            }
            if (run.length() > 0 && reply.contains(run.toString())) return true;
        }
        return false;
    }

    /**
     * Whether an answer says anything in words. The labels are references attached to a claim; a reply that carries
     * only labels has no claim in it, so it is not an answer and the page says so rather than showing it as one.
     */
    public static boolean hasContent(String answer, List<KnowledgeBase.Hit> hits) {
        String rest = withoutLabels(answer == null ? "" : answer, hits);
        int words = 0;
        for (String w : rest.split("[\\s\\p{Punct}]+")) if (!w.isBlank()) words++;
        return words >= 3;
    }

    /** The answer with every citation label taken out, so what is left is what the answer actually says. */
    public static String withoutLabels(String answer, List<KnowledgeBase.Hit> hits) {
        String out = answer == null ? "" : answer;
        for (KnowledgeBase.Hit h : hits) {
            out = out.replace("[" + h.citation() + "]", " ").replace(h.citation(), " ");
        }
        return out.trim();
    }

    /** The labels the answer actually used, in the order the answer used them. */
    public static List<String> cited(String answer, List<KnowledgeBase.Hit> hits) {
        String text = answer == null ? "" : answer;
        List<String> ordered = new ArrayList<String>();
        for (KnowledgeBase.Hit h : hits) if (!ordered.contains(h.citation())) ordered.add(h.citation());
        ordered.sort((a, b) -> Integer.compare(index(text, a), index(text, b)));
        List<String> out = new ArrayList<String>();
        for (String c : ordered) if (index(text, c) >= 0) out.add(c);
        return out;
    }

    /** Lower case, punctuation gone, single spaces: the form both sides of the echo comparison are read in. */
    private static String flat(String s) {
        return s.toLowerCase().replaceAll("[\\p{Punct}]", " ").replaceAll("\\s+", " ").trim();
    }

    /** Where the answer first names a citation, whether or not it wrote the brackets around it. */
    private static int index(String text, String citation) {
        int i = text.indexOf("[" + citation + "]");
        return i >= 0 ? i : text.indexOf(citation);
    }

    private static final java.util.Set<String> STOP = new java.util.HashSet<String>(java.util.Arrays.asList(
            "the", "and", "for", "with", "from", "that", "this", "does", "what", "when", "then", "than", "are",
            "was", "its", "they", "there", "into", "about", "have", "has", "you", "your", "our", "not", "but",
            "all", "any", "can", "will", "would", "should", "one", "two", "out", "over", "after", "before", "just",
            "like", "says", "said", "here", "which", "their", "them", "only", "also", "each", "more", "most"));

    /** The words of a sentence that carry its meaning, for asking whether a passage really contains it. */
    static java.util.Set<String> contentWords(String text) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        for (String w : flat(text == null ? "" : text).split(" ")) {
            if (w.length() >= 4 && !STOP.contains(w)) out.add(w);
        }
        return out;
    }

    /** How many of the answer's content words this passage actually contains. */
    public static int support(String answer, KnowledgeBase.Hit hit) {
        java.util.Set<String> words = contentWords(withoutLabels(answer, java.util.List.of(hit)));
        if (words.isEmpty() || hit == null) return 0;
        String passage = flat(hit.passage.text);
        int shared = 0;
        for (String w : words) if (passage.contains(w)) shared++;
        return shared;
    }

    /** The passage that best supports the answer, or null when no passage shares two of its content words. */
    public static KnowledgeBase.Hit bestSupport(String answer, List<KnowledgeBase.Hit> hits) {
        KnowledgeBase.Hit best = null;
        int bestScore = 1;
        for (KnowledgeBase.Hit h : hits) {
            int score = support(answer, h);
            if (score > bestScore) { bestScore = score; best = h; }
        }
        return best;
    }

    /**
     * What the page shows: the answer's sentences with every label the model wrote taken out, and then the passages
     * those sentences actually came from. A sentence no passage contains is marked in place instead of being given a
     * source it does not have, because a wrong label sends the reader to a file that will not back the claim.
     */
    public static String render(String answer, List<KnowledgeBase.Hit> hits) {
        String text = answer == null ? "" : answer.trim();
        if (text.isEmpty()) return I18n.t("kb.noAnswer");
        if (echoed(text, rules())) return I18n.t("kb.echoed");
        if (!hasContent(text, hits)) {
            List<String> used = cited(text, hits);
            StringBuilder warn = new StringBuilder(I18n.t("kb.labelOnly"));
            if (!used.isEmpty()) {
                warn.append("\n\n").append(I18n.t("kb.sources"));
                appendPassages(warn, used, hits);
            }
            return warn.toString();
        }
        StringBuilder body = new StringBuilder();
        java.util.LinkedHashMap<String, String> used = new java.util.LinkedHashMap<String, String>();
        // The labels come out before the split: a label contains a dot, so splitting first would cut it in half.
        for (String sentence : sentences(withoutLabels(text, hits))) {
            String clean = sentence.trim();
            if (clean.isEmpty()) continue;
            KnowledgeBase.Hit support = bestSupport(clean, hits);
            if (body.length() > 0) body.append(' ');
            body.append(clean);
            if (support == null) {
                body.append(' ').append(I18n.t("kb.unmatched"));
            } else {
                used.putIfAbsent(support.citation(), support.citation());
            }
        }
        StringBuilder b = new StringBuilder(body);
        b.append("\n\n");
        if (used.isEmpty()) {
            b.append(I18n.t("kb.unsourced"));
            return b.toString();
        }
        b.append(I18n.t("kb.sources"));
        appendPassages(b, new ArrayList<String>(used.keySet()), hits);
        return b.toString();
    }

    /** The answer split into sentences, so each one can be matched to a passage on its own. */
    static List<String> sentences(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '.' || c == '!' || c == '?' || c == '\u061F' || c == '\n' || c == '\u3002') {
                if (cur.toString().trim().length() > 0) out.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (cur.toString().trim().length() > 0) out.add(cur.toString().trim());
        return out;
    }

    private static void appendPassages(StringBuilder b, List<String> citations, List<KnowledgeBase.Hit> hits) {
        for (String c : citations) {
            b.append('\n').append("- ").append(c);
            for (KnowledgeBase.Hit h : hits) {
                if (h.citation().equals(c)) {
                    b.append("  ").append(Util.ellipsis(h.passage.text.replace('\n', ' ').trim(), 120));
                    break;
                }
            }
        }
    }
}
