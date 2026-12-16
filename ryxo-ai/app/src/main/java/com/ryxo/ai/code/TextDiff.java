package com.ryxo.ai.code;

import java.util.ArrayList;
import java.util.List;

/**
 * A line-by-line comparison of two versions of a text, computed here rather than described by a model.
 *
 * <p>Identical lines at the top and the bottom are matched first, and the differing middle is compared properly.
 * When the middle is too large for an exact comparison, the middle is reported as replaced and the result says so
 * in {@link Result#truncated}: the numbers are then a statement about the block, not a claim about each line.
 */
public final class TextDiff {

    /** What happened to a line. */
    public enum Kind { SAME, ADDED, REMOVED }

    /** One line of the comparison. A side that does not carry the line has 0 as its line number. */
    public static final class Row {
        public final Kind kind;
        public final String text;
        public final int leftLine;
        public final int rightLine;

        Row(Kind kind, String text, int leftLine, int rightLine) {
            this.kind = kind;
            this.text = text;
            this.leftLine = leftLine;
            this.rightLine = rightLine;
        }

        public String prefix() { return kind == Kind.ADDED ? "+" : kind == Kind.REMOVED ? "-" : " "; }

        @Override public String toString() { return prefix() + text; }
    }

    /** The comparison, with its counts. */
    public static final class Result {
        public final List<Row> rows;
        public final int added;
        public final int removed;
        public final int same;
        public final boolean truncated;

        Result(List<Row> rows, int added, int removed, int same, boolean truncated) {
            this.rows = rows;
            this.added = added;
            this.removed = removed;
            this.same = same;
            this.truncated = truncated;
        }

        /** A standard unified diff, so the result can leave the page and be used somewhere else. */
        public String unified(int context) {
            StringBuilder sb = new StringBuilder();
            sb.append("--- before\n+++ after\n");
            List<Integer> changed = new ArrayList<Integer>();
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).kind != Kind.SAME) changed.add(Integer.valueOf(i));
            if (changed.isEmpty()) {
                sb.append("the two versions are the same\n");
                return sb.toString();
            }
            int c = Math.max(0, context);
            int at = 0;
            while (at < changed.size()) {
                int first = changed.get(at).intValue();
                int start = Math.max(0, first - c);
                int last = first;
                while (at + 1 < changed.size() && changed.get(at + 1).intValue() - last <= 2 * c) {
                    at++;
                    last = changed.get(at).intValue();
                }
                int end = Math.min(rows.size() - 1, last + c);
                int leftStart = 0;
                int rightStart = 0;
                int leftCount = 0;
                int rightCount = 0;
                for (int i = start; i <= end; i++) {
                    Row r = rows.get(i);
                    if (r.leftLine > 0) {
                        if (leftStart == 0) leftStart = r.leftLine;
                        leftCount++;
                    }
                    if (r.rightLine > 0) {
                        if (rightStart == 0) rightStart = r.rightLine;
                        rightCount++;
                    }
                }
                sb.append("@@ -").append(leftStart).append(',').append(leftCount)
                        .append(" +").append(rightStart).append(',').append(rightCount).append(" @@\n");
                for (int i = start; i <= end; i++) sb.append(rows.get(i).prefix()).append(rows.get(i).text).append('\n');
                at++;
            }
            return sb.toString();
        }
    }

    /**
     * Above this many cells the exact comparison is skipped. The table is one int per cell, so this is the point
     * where the work would start to be felt on a small machine rather than a correctness limit.
     */
    public static final int MAX_CELLS = 4000000;

    private TextDiff() { }

    /** The lines of a text. A trailing newline does not make an empty last line, and an empty text has none. */
    public static List<String> lines(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null || text.isEmpty()) return out;
        String t = text.replace("\r\n", "\n").replace('\r', '\n');
        int from = 0;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) == '\n') {
                out.add(t.substring(from, i));
                from = i + 1;
            }
        }
        if (from < t.length()) out.add(t.substring(from));
        return out;
    }

    /** Compare the two texts. The left side is the one the page already holds; the right side is the other version. */
    public static Result compare(String left, String right) {
        List<String> a = lines(left);
        List<String> b = lines(right);
        int prefix = 0;
        while (prefix < a.size() && prefix < b.size() && a.get(prefix).equals(b.get(prefix))) prefix++;
        int suffix = 0;
        while (suffix < a.size() - prefix && suffix < b.size() - prefix
                && a.get(a.size() - 1 - suffix).equals(b.get(b.size() - 1 - suffix))) suffix++;
        List<Row> rows = new ArrayList<Row>();
        for (int i = 0; i < prefix; i++) rows.add(new Row(Kind.SAME, a.get(i), i + 1, i + 1));
        int aMid = a.size() - prefix - suffix;
        int bMid = b.size() - prefix - suffix;
        boolean truncated = (long) aMid * (long) bMid > (long) MAX_CELLS;
        if (truncated) {
            for (int i = 0; i < aMid; i++) rows.add(new Row(Kind.REMOVED, a.get(prefix + i), prefix + i + 1, 0));
            for (int i = 0; i < bMid; i++) rows.add(new Row(Kind.ADDED, b.get(prefix + i), 0, prefix + i + 1));
        } else if (aMid > 0 || bMid > 0) {
            int[][] common = new int[aMid + 1][bMid + 1];
            for (int i = aMid - 1; i >= 0; i--) {
                for (int j = bMid - 1; j >= 0; j--) {
                    common[i][j] = a.get(prefix + i).equals(b.get(prefix + j))
                            ? common[i + 1][j + 1] + 1
                            : Math.max(common[i + 1][j], common[i][j + 1]);
                }
            }
            int i = 0;
            int j = 0;
            while (i < aMid && j < bMid) {
                if (a.get(prefix + i).equals(b.get(prefix + j))) {
                    rows.add(new Row(Kind.SAME, a.get(prefix + i), prefix + i + 1, prefix + j + 1));
                    i++;
                    j++;
                } else if (common[i + 1][j] >= common[i][j + 1]) {
                    rows.add(new Row(Kind.REMOVED, a.get(prefix + i), prefix + i + 1, 0));
                    i++;
                } else {
                    rows.add(new Row(Kind.ADDED, b.get(prefix + j), 0, prefix + j + 1));
                    j++;
                }
            }
            while (i < aMid) { rows.add(new Row(Kind.REMOVED, a.get(prefix + i), prefix + i + 1, 0)); i++; }
            while (j < bMid) { rows.add(new Row(Kind.ADDED, b.get(prefix + j), 0, prefix + j + 1)); j++; }
        }
        for (int i = 0; i < suffix; i++) {
            rows.add(new Row(Kind.SAME, a.get(a.size() - suffix + i), a.size() - suffix + i + 1,
                    b.size() - suffix + i + 1));
        }
        int added = 0;
        int removed = 0;
        int same = 0;
        for (Row r : rows) {
            if (r.kind == Kind.ADDED) added++;
            else if (r.kind == Kind.REMOVED) removed++;
            else same++;
        }
        return new Result(rows, added, removed, same, truncated);
    }
}
