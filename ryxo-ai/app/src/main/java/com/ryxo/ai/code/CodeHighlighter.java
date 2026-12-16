package com.ryxo.ai.code;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Colours source text for the four languages the coding workspace highlights.
 *
 * <p>It is a tokeniser, not a parser: one pass over the text marks comments, strings, numbers and keywords, and
 * everything else stays plain. Nothing here compiles, evaluates or runs the code it reads. The spans it returns
 * cover the whole text exactly once and never overlap, so a view can draw the source without losing or doubling a
 * character, and a half-written line cannot make it throw.
 */
public final class CodeHighlighter {

    /** What a run of characters is, for colouring. */
    public enum Kind { PLAIN, KEYWORD, STRING, COMMENT, NUMBER }

    /** One run of characters of the source, all of one kind. Offsets are half-open: [start, end). */
    public static final class Span {
        public final int start;
        public final int end;
        public final Kind kind;

        Span(int start, int end, Kind kind) {
            this.start = start;
            this.end = end;
            this.kind = kind;
        }

        public String text(String source) { return source.substring(start, end); }

        @Override public String toString() { return kind + "[" + start + "," + end + ")"; }
    }

    /** The languages with a highlighter. Any other language opens unhighlighted, which the page says in words. */
    public static final String[] HIGHLIGHTED = {"Java", "Python", "JavaScript", "TypeScript"};

    private static final Set<String> JAVA = set("abstract", "assert", "boolean", "break", "byte", "case", "catch",
            "char", "class", "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
            "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long",
            "native", "new", "package", "private", "protected", "public", "record", "return", "sealed", "short",
            "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try",
            "var", "void", "volatile", "while", "yield", "true", "false", "null");

    private static final Set<String> PYTHON = set("and", "as", "assert", "async", "await", "break", "class",
            "continue", "def", "del", "elif", "else", "except", "False", "finally", "for", "from", "global", "if",
            "import", "in", "is", "lambda", "None", "nonlocal", "not", "or", "pass", "raise", "return", "True", "try",
            "while", "with", "yield");

    private static final Set<String> JAVASCRIPT = set("async", "await", "break", "case", "catch", "class", "const",
            "continue", "debugger", "default", "delete", "do", "else", "export", "extends", "false", "finally", "for",
            "function", "get", "if", "import", "in", "instanceof", "let", "new", "null", "of", "return", "set",
            "static", "super", "switch", "this", "throw", "true", "try", "typeof", "undefined", "var", "void",
            "while", "with", "yield");

    private static final Set<String> TYPESCRIPT = typescript();

    private CodeHighlighter() { }

    private static Set<String> set(String... words) { return new HashSet<String>(Arrays.asList(words)); }

    /** TypeScript is JavaScript plus the type words, so the two lists cannot drift apart. */
    private static Set<String> typescript() {
        Set<String> words = new HashSet<String>(JAVASCRIPT);
        words.addAll(Arrays.asList("abstract", "any", "as", "bigint", "boolean", "declare", "enum", "implements",
                "infer", "interface", "is", "keyof", "namespace", "never", "number", "object", "private", "protected",
                "public", "readonly", "satisfies", "string", "symbol", "type", "unknown"));
        return words;
    }

    /** Whether this language gets colours at all. The page says so when it does not. */
    public static boolean highlights(String language) {
        if (language == null) return false;
        for (String l : HIGHLIGHTED) if (l.equals(language)) return true;
        return false;
    }

    /**
     * The whole text as runs of characters. An unhighlighted language comes back as one plain span, so callers
     * never need a second path for it.
     */
    public static List<Span> highlight(String source, String language) {
        List<Span> out = new ArrayList<Span>();
        if (source == null || source.isEmpty()) return out;
        if (!highlights(language)) {
            out.add(new Span(0, source.length(), Kind.PLAIN));
            return out;
        }
        boolean python = "Python".equals(language);
        boolean backticks = "JavaScript".equals(language) || "TypeScript".equals(language);
        Set<String> keywords = python ? PYTHON : ("Java".equals(language) ? JAVA : TYPESCRIPT);
        int n = source.length();
        int plainFrom = 0;
        int i = 0;
        while (i < n) {
            char c = source.charAt(i);
            boolean lineComment = python ? c == '#' : (c == '/' && i + 1 < n && source.charAt(i + 1) == '/');
            if (lineComment) {
                add(out, plainFrom, i, Kind.PLAIN);
                int end = source.indexOf('\n', i);
                if (end < 0) end = n;
                out.add(new Span(i, end, Kind.COMMENT));
                i = end;
                plainFrom = end;
                continue;
            }
            if (!python && c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                add(out, plainFrom, i, Kind.PLAIN);
                int close = source.indexOf("*/", i + 2);
                int end = close < 0 ? n : close + 2;
                out.add(new Span(i, end, Kind.COMMENT));
                i = end;
                plainFrom = end;
                continue;
            }
            if (c == '"' || c == '\'' || (backticks && c == '`')) {
                add(out, plainFrom, i, Kind.PLAIN);
                int end = scanString(source, i, c, c == '`');
                out.add(new Span(i, end, Kind.STRING));
                i = end;
                plainFrom = end;
                continue;
            }
            if (Character.isDigit(c) && (i == 0 || !isIdentifierPart(source.charAt(i - 1)))) {
                int end = scanNumber(source, i);
                if (end > i) {
                    add(out, plainFrom, i, Kind.PLAIN);
                    out.add(new Span(i, end, Kind.NUMBER));
                    i = end;
                    plainFrom = end;
                    continue;
                }
            }
            if (isIdentifierStart(c)) {
                int end = i + 1;
                while (end < n && isIdentifierPart(source.charAt(end))) end++;
                if (keywords.contains(source.substring(i, end))) {
                    add(out, plainFrom, i, Kind.PLAIN);
                    out.add(new Span(i, end, Kind.KEYWORD));
                    plainFrom = end;
                }
                i = end;
                continue;
            }
            i++;
        }
        add(out, plainFrom, n, Kind.PLAIN);
        return out;
    }

    /** How many lines the text has, counting a final line that has no line break after it. */
    public static int lineCount(String source) {
        if (source == null || source.isEmpty()) return 0;
        int lines = 1;
        for (int i = 0; i < source.length(); i++) if (source.charAt(i) == '\n') lines++;
        return lines;
    }

    private static void add(List<Span> out, int from, int to, Kind kind) {
        if (to > from) out.add(new Span(from, to, kind));
    }

    /**
     * The end of the string that starts at {@code start}. An unterminated string ends at the line break, or at the
     * end of the text, and never runs past it: a view of half-written code must still draw.
     */
    private static int scanString(String s, int start, char quote, boolean multiline) {
        int n = s.length();
        boolean triple = start + 2 < n && s.charAt(start + 1) == quote && s.charAt(start + 2) == quote;
        if (triple) {
            int close = s.indexOf("" + quote + quote + quote, start + 3);
            return close < 0 ? n : close + 3;
        }
        int i = start + 1;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\\') { i += 2; continue; }
            if (c == quote) return i + 1;
            if (c == '\n' && !multiline) return i;
            i++;
        }
        return n;
    }

    /** The end of the number that starts at {@code start}, or {@code start} when it is not one after all. */
    private static int scanNumber(String s, int start) {
        int n = s.length();
        int i = start;
        boolean hex = false;
        if (s.charAt(i) == '0' && i + 1 < n) {
            char k = s.charAt(i + 1);
            if (k == 'x' || k == 'X' || k == 'b' || k == 'B' || k == 'o' || k == 'O') {
                hex = true;
                i += 2;
            }
        }
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isDigit(c) || c == '_' || c == '.') { i++; continue; }
            if (hex && isHexDigit(c)) { i++; continue; }
            if ((c == 'e' || c == 'E') && i + 1 < n && Character.isDigit(s.charAt(i + 1))) { i += 2; continue; }
            if ((c == 'e' || c == 'E') && i + 2 < n && (s.charAt(i + 1) == '+' || s.charAt(i + 1) == '-')
                    && Character.isDigit(s.charAt(i + 2))) { i += 3; continue; }
            if (c == 'f' || c == 'F' || c == 'd' || c == 'D' || c == 'l' || c == 'L') { i++; }
            break;
        }
        return i > start ? i : start;
    }

    private static boolean isHexDigit(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    private static boolean isIdentifierStart(char c) {
        return Character.isLetter(c) || c == '_' || c == '$';
    }

    private static boolean isIdentifierPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }
}
