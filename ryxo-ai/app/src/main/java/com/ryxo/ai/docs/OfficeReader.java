package com.ryxo.ai.docs;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * DOCX, XLSX and PPTX text, read straight from the document's own XML with the JDK. No conversion service and
 * nothing leaves the machine; the text says which page, sheet or slide it came from.
 */
public final class OfficeReader implements DocumentReader {

    @Override public String name() { return "office"; }

    @Override
    public boolean supports(Path file) {
        String n = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return n.endsWith(".docx") || n.endsWith(".xlsx") || n.endsWith(".pptx");
    }

    @Override
    public String read(Path file) throws IOException {
        String n = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (n.endsWith(".docx")) return docx(file);
        if (n.endsWith(".xlsx")) return xlsx(file);
        return pptx(file);
    }

    private String docx(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry e = zip.getEntry("word/document.xml");
            if (e == null) throw new IOException("this .docx has no word/document.xml");
            String xml = read(zip, e);
            String text = xml.replaceAll("<w:tab[^>]*/>", "\t").replaceAll("<w:br[^>]*/>", "\n")
                    .replaceAll("</w:p>", "\n");
            return clean(text);
        }
    }

    private String xlsx(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<String> shared = new ArrayList<String>();
            ZipEntry sst = zip.getEntry("xl/sharedStrings.xml");
            if (sst != null) {
                String xml = read(zip, sst);
                for (String si : between(xml, "<si>", "</si>")) shared.add(unescape(stripTags(si)));
            }
            List<String> sheets = new ArrayList<String>();
            for (ZipEntry e : entries(zip)) {
                if (e.getName().startsWith("xl/worksheets/sheet") && e.getName().endsWith(".xml")) sheets.add(e.getName());
            }
            sheets.sort(Comparator.naturalOrder());
            StringBuilder out = new StringBuilder();
            for (String sheet : sheets) {
                out.append("\n[[sheet ").append(sheet.replaceAll(".*/sheet|\\.xml", "")).append("]]\n");
                String xml = read(zip, zip.getEntry(sheet));
                for (String row : between(xml, "<row", "</row>")) {
                    List<String> cells = new ArrayList<String>();
                    for (String c : between(row, "<c", "</c>")) {
                        String value = "";
                        int vStart = c.indexOf("<v>");
                        if (vStart >= 0) {
                            int vEnd = c.indexOf("</v>", vStart);
                            if (vEnd > vStart) value = c.substring(vStart + 3, vEnd);
                        }
                        if (c.contains("t=\"s\"") && !value.isEmpty()) {
                            try {
                                int idx = Integer.parseInt(value.trim());
                                if (idx >= 0 && idx < shared.size()) value = shared.get(idx);
                            } catch (NumberFormatException ignored) { }
                        }
                        cells.add(unescape(value.trim()));
                    }
                    out.append(String.join(" | ", cells)).append("\n");
                }
            }
            return out.toString().trim();
        }
    }

    private String pptx(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<String> slides = new ArrayList<String>();
            for (ZipEntry e : entries(zip)) {
                if (e.getName().startsWith("ppt/slides/slide") && e.getName().endsWith(".xml")) slides.add(e.getName());
            }
            slides.sort(Comparator.comparingInt(s -> {
                String num = s.replaceAll("[^0-9]", "");
                return num.isEmpty() ? 0 : Integer.parseInt(num);
            }));
            StringBuilder out = new StringBuilder();
            int i = 1;
            for (String slide : slides) {
                out.append("\n[[slide ").append(i++).append("]]\n");
                out.append(clean(read(zip, zip.getEntry(slide)))).append("\n");
            }
            return out.toString().trim();
        }
    }

    private static List<ZipEntry> entries(ZipFile zip) {
        List<ZipEntry> out = new ArrayList<ZipEntry>();
        var en = zip.entries();
        while (en.hasMoreElements()) out.add(en.nextElement());
        return out;
    }

    private static String read(ZipFile zip, ZipEntry e) throws IOException {
        try (InputStream in = zip.getInputStream(e)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> between(String haystack, String open, String close) {
        List<String> out = new ArrayList<String>();
        int i = 0;
        while (true) {
            int a = haystack.indexOf(open, i);
            if (a < 0) break;
            int b = haystack.indexOf(close, a);
            if (b < 0) break;
            out.add(haystack.substring(a, b + close.length()));
            i = b + close.length();
        }
        return out;
    }

    private static String stripTags(String xml) {
        return xml.replaceAll("<[^>]+>", "");
    }

    private static String clean(String xml) {
        String text = stripTags(xml);
        return unescape(text).replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").trim();
    }

    private static String unescape(String s) {
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'").replace("&#160;", " ");
    }
}
