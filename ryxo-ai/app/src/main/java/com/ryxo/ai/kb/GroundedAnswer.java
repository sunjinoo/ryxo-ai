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

    /** The question, under the passages, with the citation rule stated as a condition on the answer. */
    public static String prompt(String question, List<KnowledgeBase.Hit> hits) {
        return "Answer this question from the passages below and from nothing else.\n\n"
                + sources(hits) + "\n\nQuestion: " + question
                + "\n\nAfter every sentence that comes from a passage, put that passage's label in square brackets, "
                + "written exactly as it appears above. If the passages do not answer the question, say so and cite "
                + "nothing: a guess is worse than a gap here.";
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

    /** Where the answer first names a citation, whether or not it wrote the brackets around it. */
    private static int index(String text, String citation) {
        int i = text.indexOf("[" + citation + "]");
        return i >= 0 ? i : text.indexOf(citation);
    }

    /** What the page shows: the answer as written, then the passages it used, or a warning that it used none. */
    public static String render(String answer, List<KnowledgeBase.Hit> hits) {
        String text = answer == null ? "" : answer.trim();
        List<String> used = cited(text, hits);
        StringBuilder b = new StringBuilder(text);
        b.append("\n\n");
        if (used.isEmpty()) {
            b.append(I18n.t("kb.unsourced"));
            return b.toString();
        }
        b.append(I18n.t("kb.sources"));
        for (String c : used) {
            b.append('\n').append("- ").append(c);
            for (KnowledgeBase.Hit h : hits) {
                if (h.citation().equals(c)) {
                    b.append("  ").append(Util.ellipsis(h.passage.text.replace('\n', ' ').trim(), 120));
                    break;
                }
            }
        }
        return b.toString();
    }
}
