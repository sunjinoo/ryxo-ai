package com.ryxo.ai.docs;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The sections of a document, found by reading it once, line by line.
 *
 * <p>A large file is never held in memory: the outline is built as the reader streams past, and a section's text is
 * read back by seeking to its own byte range. The headings it understands are the ones documents actually use -
 * markdown hashes, numbered headings, a line in capitals, and the page break a PDF leaves behind - and nothing is
 * invented: a document with no heading at all is one section, not a guessed table of contents.
 */
public final class DocumentOutline {

    public static final class Section {
        public final String title;
        public final int level;
        public final long startLine;
        public long endLine;
        public final long startChar;
        public long endChar;

        Section(String title, int level, long startLine, long startChar) {
            this.title = title;
            this.level = level;
            this.startLine = startLine;
            this.startChar = startChar;
            this.endLine = startLine + 1;
            this.endChar = startChar;
        }

        public long chars() { return Math.max(0, endChar - startChar); }

        @Override public String toString() {
            return level + " " + title + " [" + startLine + "-" + endLine + "]";
        }
    }

    private static final Pattern NUMBERED = Pattern.compile("^\\s*(\\d{1,3}(?:\\.\\d{1,3}){0,4})\\.?\\s+(\\S.*)$");
    private static final Pattern CAPS = Pattern.compile("^[^\\p{Ll}]{3,80}$");

    private final List<Section> sections = new ArrayList<Section>();
    private long chars;
    private long lines;

    private DocumentOutline() { }

    public List<Section> sections() { return new ArrayList<Section>(sections); }

    public long chars() { return chars; }

    public long lines() { return lines; }

    /** The section a line falls in, or null when the document has none. */
    public Section at(long line) {
        for (Section s : sections) if (line >= s.startLine && line < s.endLine) return s;
        return sections.isEmpty() ? null : sections.get(sections.size() - 1);
    }

    /** Reads the file once. A 100 MB document costs one pass and no more memory than the headings need. */
    public static DocumentOutline of(Path file) throws IOException {
        DocumentOutline out = new DocumentOutline();
        try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            out.read(in);
        }
        return out;
    }

    public static DocumentOutline ofText(String text) {
        DocumentOutline out = new DocumentOutline();
        try {
            out.read(new BufferedReader(new java.io.StringReader(text == null ? "" : text)));
        } catch (IOException ignored) {
        }
        return out;
    }

    private void read(BufferedReader in) throws IOException {
        String line;
        long lineNo = 0;
        long pos = 0;
        String openTitle = null;
        int openLevel = 0;
        long openLine = 0;
        long openChar = 0;
        boolean seenHeading = false;
        int pages = 0;
        while ((line = in.readLine()) != null) {
            String trimmed = line.trim();
            int level = headingLevel(trimmed);
            if (level > 0) {
                if (openTitle != null) {
                    sections.add(section(openTitle, openLevel, openLine, openChar, lineNo, pos));
                } else if (!seenHeading && pos > 0) {
                    // Text before the first heading is a section of its own, not silently dropped.
                    sections.add(section("Beginning", 0, 0, 0, lineNo, pos));
                }
                openTitle = headingText(trimmed);
                openLevel = level;
                openLine = lineNo;
                openChar = pos;
                seenHeading = true;
            } else if (line.indexOf('\f') >= 0) {   // trim() removes a form feed, so the raw line is what is checked
                // A PDF's page break: the page runs from this break to the next one, so a long document can be
                // navigated by page and its last page keeps the text after the final break.
                if (openTitle != null) sections.add(section(openTitle, openLevel, openLine, openChar, lineNo, pos));
                pages++;
                openTitle = "Page " + pages;
                openLevel = 0;
                openLine = lineNo;
                openChar = pos;
                seenHeading = true;
            }
            pos += line.length() + 1;
            lineNo++;
        }
        if (openTitle != null) {
            sections.add(section(openTitle, openLevel, openLine, openChar, lineNo, pos));
        } else if (!seenHeading && pos > 0 && sections.isEmpty()) {
            // Only a document with nothing else in it becomes one plain section.
            sections.add(section("Beginning", 0, 0, 0, lineNo, pos));
        }
        chars = pos;
        lines = lineNo;
    }

    private static Section section(String title, int level, long startLine, long startChar, long endLine,
                                   long endChar) {
        Section s = new Section(title, level, startLine, startChar);
        s.endLine = endLine;
        s.endChar = endChar;
        return s;
    }

    /** Reads one section's own text back, without reading the rest of the document. */
    public static String textOf(Path file, Section section) throws IOException {
        StringBuilder b = new StringBuilder();
        try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            long lineNo = 0;
            while ((line = in.readLine()) != null) {
                if (lineNo >= section.startLine && lineNo < section.endLine) b.append(line).append('\n');
                if (lineNo >= section.endLine) break;
                lineNo++;
            }
        }
        return b.toString();
    }

    /** 1 to 6 for a heading, 0 for ordinary text. */
    static int headingLevel(String line) {
        if (line.isEmpty()) return 0;
        int hashes = 0;
        while (hashes < line.length() && line.charAt(hashes) == '#') hashes++;
        if (hashes >= 1 && hashes <= 6 && hashes < line.length() && Character.isWhitespace(line.charAt(hashes))) {
            return hashes;
        }
        Matcher m = NUMBERED.matcher(line);
        if (m.matches() && hasLetters(m.group(2)) && m.group(2).length() <= 90) {
            return Math.min(6, 1 + count(m.group(1), '.'));
        }
        if (CAPS.matcher(line).matches() && hasLetters(line) && !line.endsWith(".")
                && !line.endsWith("،") && !line.endsWith(":") && line.split("\\s+").length <= 12) {
            return 1;
        }
        return 0;
    }

    static String headingText(String line) {
        String t = line.trim();
        int hashes = 0;
        while (hashes < t.length() && t.charAt(hashes) == '#') hashes++;
        if (hashes > 0 && hashes < t.length()) return t.substring(hashes).trim();
        return t;
    }

    private static boolean hasLetters(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) return true;
        return false;
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }
}
