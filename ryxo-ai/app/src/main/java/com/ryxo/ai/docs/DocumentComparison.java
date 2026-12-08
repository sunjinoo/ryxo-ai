package com.ryxo.ai.docs;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What changed between two documents, section by section.
 *
 * <p>Sections are matched by their heading, ignoring case and spacing. A heading in one and not the other is added or
 * removed; a heading in both whose text changed is marked changed, with the size of the change. Nothing is called a
 * change on a guess: a section whose words overlap heavily is reported as the same, and the overlap is shown so the
 * judgement can be checked.
 */
public final class DocumentComparison {

    public enum Kind { ADDED, REMOVED, CHANGED, SAME }

    public static final class Change {
        public final String title;
        public final Kind kind;
        public final int wordsBefore;
        public final int wordsAfter;
        /** 0..1: how much of the smaller section's words appear in the other. */
        public final double overlap;
        public final String sectionBefore;
        public final String sectionAfter;

        Change(String title, Kind kind, int before, int after, double overlap, String a, String b) {
            this.title = title;
            this.kind = kind;
            this.wordsBefore = before;
            this.wordsAfter = after;
            this.overlap = overlap;
            this.sectionBefore = a;
            this.sectionAfter = b;
        }

        @Override public String toString() {
            return kind + " " + title + " (" + wordsBefore + " -> " + wordsAfter + " words, "
                    + Math.round(overlap * 100) + "%)";
        }
    }

    private DocumentComparison() { }

    public static List<Change> compare(Path before, Path after) throws IOException {
        return compare(DocumentOutline.of(before), before, DocumentOutline.of(after), after);
    }

    public static List<Change> compare(DocumentOutline outlineA, Path a, DocumentOutline outlineB, Path b)
            throws IOException {
        Map<String, String[]> textsA = texts(outlineA, a);
        Map<String, String[]> textsB = texts(outlineB, b);
        List<Change> out = new ArrayList<Change>();
        for (Map.Entry<String, String[]> e : textsA.entrySet()) {
            String title = e.getValue()[0];
            String body = e.getValue()[1];
            String[] other = textsB.get(e.getKey());
            if (other == null) {
                out.add(new Change(title, Kind.REMOVED, words(body), 0, 0, body, ""));
                continue;
            }
            double overlap = overlap(body, other[1]);
            out.add(new Change(title, overlap >= 0.85 ? Kind.SAME : Kind.CHANGED,
                    words(body), words(other[1]), overlap, body, other[1]));
        }
        for (Map.Entry<String, String[]> e : textsB.entrySet()) {
            if (!textsA.containsKey(e.getKey())) {
                out.add(new Change(e.getValue()[0], Kind.ADDED, 0, words(e.getValue()[1]), 0, "", e.getValue()[1]));
            }
        }
        return out;
    }

    /** The counts a page can show without opening every section again. */
    public static String summary(List<Change> changes) {
        int added = 0, removed = 0, changed = 0, same = 0;
        for (Change c : changes) {
            switch (c.kind) {
                case ADDED: added++; break;
                case REMOVED: removed++; break;
                case CHANGED: changed++; break;
                default: same++;
            }
        }
        return added + " added, " + removed + " removed, " + changed + " changed, " + same + " unchanged";
    }

    /** Section bodies by normalised heading. A heading that repeats is kept apart by its position. */
    /** Each section as {title as written, its text}, keyed by the heading and which time it appears. */
    private static Map<String, String[]> texts(DocumentOutline outline, Path file) throws IOException {
        Map<String, String[]> out = new LinkedHashMap<String, String[]>();
        Map<String, Integer> seen = new LinkedHashMap<String, Integer>();
        for (DocumentOutline.Section s : outline.sections()) {
            String key = normalise(s.title);
            // The second "Notes" in a document is matched with the second "Notes" in the other, not with the first.
            int occurrence = seen.merge(key, 1, Integer::sum);
            out.put(key + "#" + occurrence, new String[]{s.title, DocumentOutline.textOf(file, s)});
        }
        return out;
    }

    private static String normalise(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private static int words(String s) {
        if (s == null) return 0;
        String t = s.trim();
        return t.isEmpty() ? 0 : t.split("\\s+").length;
    }

    /** How much of the smaller section is present in the other, by distinct words. */
    static double overlap(String a, String b) {
        List<String> wa = tokens(a);
        List<String> wb = tokens(b);
        if (wa.isEmpty() && wb.isEmpty()) return 1.0;
        if (wa.isEmpty() || wb.isEmpty()) return 0.0;
        List<String> small = wa.size() <= wb.size() ? wa : wb;
        List<String> big = wa.size() <= wb.size() ? wb : wa;
        Map<String, Integer> pool = new LinkedHashMap<String, Integer>();
        for (String w : big) pool.merge(w, 1, Integer::sum);
        int found = 0;
        for (String w : small) {
            Integer left = pool.get(w);
            if (left != null && left > 0) {
                found++;
                pool.put(w, left - 1);
            }
        }
        return found / (double) small.size();
    }

    private static List<String> tokens(String s) {
        List<String> out = new ArrayList<String>();
        if (s == null) return out;
        for (String w : s.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if (!w.isEmpty()) out.add(w);
        return out;
    }
}
