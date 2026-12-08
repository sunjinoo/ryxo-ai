package com.ryxo.ai.voice;

import com.ryxo.ai.core.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The text the voice is given, as opposed to the text the application wrote.
 *
 * Egyptian Arabic is written the way people type it, which is not the way it is said: undiacritised letters, and
 * words spelled by habit. An acoustic model reads what it is given, so a sentence typed that way comes out as
 * letters rather than words. This class sits between the two: it asks the local model to rewrite a sentence into the
 * way it is spoken, keeps the answer, and hands the answer to the engine.
 *
 * Three rules, because a rewrite must never make the product worse than no rewrite:
 *  - the original text is what is spoken until a rewrite exists, so nothing waits on a model call;
 *  - a rewrite is kept per distinct source string and reused, so a fixed sentence costs one inference ever;
 *  - a rewrite that is empty, far longer or far shorter than the original is discarded and the original is spoken.
 */
public final class SpokenText {

    /** What rewrites a sentence into the way it is spoken. The local chat engine is the intended implementation. */
    public interface Rewriter {
        String rewrite(String text) throws Exception;
    }

    private static final int MAX_ENTRIES = 500;
    private static final double MIN_RATIO = 0.5;
    private static final double MAX_RATIO = 2.0;

    private final Map<String, String> cache = new LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_ENTRIES;
        }
    };
    private final Path file;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ryxo-spoken-text");
        t.setDaemon(true);
        return t;
    });
    private Rewriter rewriter;
    private int rewrites;
    private int rejected;

    /** @param file where the rewritten sentences are kept between runs; null keeps them in memory only. */
    public SpokenText(Path file) {
        this.file = file;
        load();
    }

    public void setRewriter(Rewriter rewriter) {
        this.rewriter = rewriter;
    }

    /** What the engine should be given for this text: the rewrite when one exists, otherwise the text itself. */
    public synchronized String speakable(String text) {
        if (text == null) return "";
        String hit = cache.get(text);
        return hit == null ? text : hit;
    }

    public synchronized boolean known(String text) {
        return cache.containsKey(text);
    }

    public synchronized int size() {
        return cache.size();
    }

    public synchronized int rewrites() {
        return rewrites;
    }

    public synchronized int rejected() {
        return rejected;
    }

    /**
     * Ask for a rewrite in the background, once per distinct string. Nothing waits for it: the next playback of the
     * same string uses the result, and this one uses whatever is known now.
     */
    public void request(String text) {
        if (text == null || text.trim().isEmpty() || rewriter == null) return;
        synchronized (this) {
            if (cache.containsKey(text)) return;
        }
        if (!busy.compareAndSet(false, true)) return;
        worker.submit(() -> {
            try {
                String out = rewriter.rewrite(text);
                synchronized (this) {
                    if (plausible(text, out)) {
                        cache.put(text, out.trim());
                        rewrites++;
                        save();
                    } else {
                        rejected++;
                        Log.info("voice", "rewrite rejected: not the same sentence as the original, original kept");
                    }
                }
            } catch (Exception e) {
                synchronized (this) {
                    rejected++;
                }
                Log.warn("voice", "rewrite failed, original kept: " + e.getMessage());
            } finally {
                busy.set(false);
            }
        });
    }

    /** Asks for every string now, so a fixed sentence has been rewritten before it is ever spoken. */
    public void warm(Iterable<String> strings) {
        for (String s : strings) request(s);
    }

    /**
     * A rewrite is kept only when it says something: not empty, and not so much longer or shorter than the original
     * that it is a different sentence.
     */
    public static boolean plausible(String source, String rewrite) {
        if (rewrite == null) return false;
        String out = rewrite.trim();
        if (out.isEmpty()) return false;
        if (out.equals(source.trim())) return false;
        int a = source.trim().length();
        int b = out.length();
        if (a == 0) return false;
        double ratio = (double) b / (double) a;
        if (ratio < MIN_RATIO || ratio > MAX_RATIO) return false;
        return sameShape(source, out);
    }

    /**
     * A rewrite may respell a word; it may not replace one. Word for word, the rewrite has to be recognisably the
     * same word, which is what stops a small model turning a greeting into a name, as it did in testing.
     */
    static boolean sameShape(String source, String rewrite) {
        String[] a = tokens(source);
        String[] b = tokens(rewrite);
        if (a.length == 0 || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (overlap(a[i], b[i]) < 0.5) return false;
        return true;
    }

    private static String[] tokens(String s) {
        String t = s.replaceAll("[\\p{Punct}\\u060C\\u061B\\u061F\\u066B\\u066C]", " ").trim();
        return t.isEmpty() ? new String[0] : t.split("\\s+");
    }

    /** How much of the shorter word survives in the longer one, as a share of the shorter one: a respelling
     *  usually lengthens a word, so the longer one is not held against it, while a different word shares little
     *  either way. */
    static double overlap(String x, String y) {
        if (x.isEmpty() || y.isEmpty()) return 0;
        int[] left = new int[65536];
        for (char c : x.toCharArray()) left[c]++;
        int shared = 0;
        for (char c : y.toCharArray()) if (left[c] > 0) { shared++; left[c]--; }
        return (double) shared / Math.min(x.length(), y.length());
    }

    private void load() {
        if (file == null || !Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                cache.put(unescape(line.substring(0, tab)), unescape(line.substring(tab + 1)));
            }
        } catch (IOException e) {
            Log.warn("voice", "spoken text cache unreadable: " + e.getMessage());
        }
    }

    private void save() {
        if (file == null) return;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cache.entrySet()) {
            sb.append(escape(e.getKey())).append('\t').append(escape(e.getValue())).append('\n');
        }
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.write(file, sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.warn("voice", "spoken text cache unwritable: " + e.getMessage());
        }
    }

    /** One line per pair, so tabs and newlines in a sentence cannot break the file. */
    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n");
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                if (n == 't') sb.append('\t');
                else if (n == 'n') sb.append('\n');
                else sb.append(n);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
