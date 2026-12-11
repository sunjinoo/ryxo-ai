package com.ryxo.ai.docs;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.TokenListener;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Imports documents, splits them into chunks, searches inside them and asks the model about them. */
public final class DocumentService {

    public static final class Document {
        public String id;
        public String path;
        public String name;
        public long bytes;
        public String sha256;
        public int chars;
        public String added;
        public List<String> chunks = new ArrayList<String>();

        public Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", id);
            m.put("path", path);
            m.put("name", name);
            m.put("bytes", bytes);
            m.put("sha256", sha256);
            m.put("chars", chars);
            m.put("added", added);
            m.put("chunks", new ArrayList<Object>(chunks));
            return m;
        }

        static Document fromJson(Map<String, Object> m) {
            Document d = new Document();
            d.id = Json.str(m.get("id"), "");
            d.path = Json.str(m.get("path"), "");
            d.name = Json.str(m.get("name"), "");
            d.bytes = Json.lng(m.get("bytes"), 0);
            d.sha256 = Json.str(m.get("sha256"), "");
            d.chars = Json.i(m.get("chars"), 0);
            d.added = Json.str(m.get("added"), "");
            for (Object o : Json.arr(m.get("chunks"))) d.chunks.add(String.valueOf(o));
            return d;
        }
    }

    private final Path dir;
    private final List<DocumentReader> readers = new ArrayList<DocumentReader>();
    private final List<Document> documents = new ArrayList<Document>();

    public DocumentService(Path dir) {
        this.dir = dir;
        try { Files.createDirectories(dir); } catch (IOException e) { Log.error("docs", "cannot create documents dir", e); }
        readers.add(new PdfReader());
        readers.add(new OfficeReader());
        readers.add(new TextReader());
        load();
    }

    private void load() {
        Path index = dir.resolve("index.json");
        if (!Files.exists(index)) return;
        try {
            Map<String, Object> root = Json.parseObject(Util.readText(index));
            for (Object o : Json.arr(root.get("documents"))) documents.add(Document.fromJson(Json.obj(o)));
        } catch (Exception e) {
            Log.warn("docs", "document index unreadable: " + e.getMessage());
        }
    }

    private void save() {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        List<Object> list = new ArrayList<Object>();
        for (Document d : documents) list.add(d.toJson());
        root.put("documents", list);
        try {
            Util.writeText(dir.resolve("index.json"), Json.pretty(root));
        } catch (IOException e) {
            Log.error("docs", "cannot save document index", e);
        }
    }

    public List<String> supportedExtensions() {
        return List.of(".txt", ".md", ".csv", ".tsv", ".json", ".xml", ".html", ".pdf", ".docx", ".xlsx", ".pptx",
                ".java", ".js", ".py", ".css", ".sql", ".log");
    }

    public boolean canRead(Path file) {
        for (DocumentReader r : readers) if (r.supports(file)) return true;
        return false;
    }

    public Document importFile(Path file) throws IOException {
        if (!Files.exists(file)) throw new IOException("file not found: " + file);
        if (!canRead(file)) throw new IOException("no reader handles " + file.getFileName());
        String text = null;
        for (DocumentReader r : readers) {
            if (!r.supports(file)) continue;
            try {
                text = r.read(file);
                break;
            } catch (IOException e) {
                Log.warn("docs", r.name() + " could not read " + file.getFileName() + ": " + e.getMessage());
            }
        }
        if (text == null) throw new IOException("every reader failed on " + file.getFileName());
        Document d = new Document();
        d.id = Util.shortId();
        d.path = file.toAbsolutePath().toString();
        d.name = file.getFileName().toString();
        d.bytes = Files.size(file);
        d.sha256 = Util.sha256(file);
        d.chars = text.length();
        d.added = Util.nowIso();
        d.chunks = chunk(text);
        documents.add(d);
        save();
        return d;
    }

    public static List<String> chunk(String text) {
        List<String> out = new ArrayList<String>();
        int size = 1200;
        String[] paras = text.split("\\n\\s*\\n");
        StringBuilder current = new StringBuilder();
        for (String p : paras) {
            if (current.length() + p.length() > size && current.length() > 0) {
                out.add(current.toString().trim());
                current.setLength(0);
            }
            if (p.length() > size) {
                for (int i = 0; i < p.length(); i += size) out.add(p.substring(i, Math.min(p.length(), i + size)).trim());
            } else {
                current.append(p).append("\n\n");
            }
        }
        if (current.length() > 0) out.add(current.toString().trim());
        return out;
    }

    public List<Document> all() { return new ArrayList<Document>(documents); }

    public Document byId(String id) {
        for (Document d : documents) if (d.id.equals(id)) return d;
        return null;
    }

    public void remove(String id) {
        documents.removeIf(d -> d.id.equals(id));
        save();
    }

    public String fullText(String id) {
        Document d = byId(id);
        return d == null ? "" : String.join("\n\n", d.chunks);
    }

    /**
     * Snippets with their chunk number, for the result list a person scans in the window.
     *
     * Each hit is cut to 400 characters on purpose: a list of long hits pushes the other hits off the screen, and a
     * snippet is a signpost, not the reading. This is NOT the model's view of the document - see passages().
     */
    public List<String> search(String id, String query, int max) {
        Document d = byId(id);
        List<String> out = new ArrayList<String>();
        if (d == null || query == null || query.trim().isEmpty()) return out;
        String[] words = query.toLowerCase().split("[^\\p{L}\\p{N}]+");
        for (int i = 0; i < d.chunks.size(); i++) {
            String chunk = d.chunks.get(i);
            String lower = chunk.toLowerCase();
            int hits = 0;
            for (String w : words) if (w.length() >= 3 && lower.contains(w)) hits++;
            if (hits > 0) {
                out.add("[chunk " + (i + 1) + "] " + Util.ellipsis(chunk, 400));
                if (out.size() >= max) break;
            }
        }
        return out;
    }

    /**
     * The passages the model reads, which is a different need from the snippets the window shows.
     *
     * search() cuts every hit to 400 characters because a snippet list is for a person scanning a result list. The
     * model has no screen: cutting its passage hides the rest of the chunk, and a question whose answer sits past the
     * cut gets answered from whatever else fell inside it. Measured on the shipped Lite weights on 11 December 2026:
     * the same nine document questions scored 4 of 9 with the 400-character cut and 8 of 9 with the whole chunk, the
     * only difference between the two runs being this line. So the two needs get two methods: search() for the window,
     * passages() for the model. Same retrieval, same chunk numbering, whole text.
     */
    public List<String> passages(String id, String query, int max) {
        Document d = byId(id);
        List<String> out = new ArrayList<String>();
        if (d == null || query == null || query.trim().isEmpty()) return out;
        String[] words = query.toLowerCase().split("[^\\p{L}\\p{N}]+");
        for (int i = 0; i < d.chunks.size(); i++) {
            String chunk = d.chunks.get(i);
            String lower = chunk.toLowerCase();
            int hits = 0;
            for (String w : words) if (w.length() >= 3 && lower.contains(w)) hits++;
            if (hits > 0) {
                out.add("[chunk " + (i + 1) + "] " + chunk);
                if (out.size() >= max) break;
            }
        }
        return out;
    }

    /** Asks the model about a document. Empty text when the model is not running; the caller says so. */
    public String ask(String id, String question, EngineManager engines, int maxChunks) {
        return answer(id, question, engines, maxChunks).text;
    }

    /**
     * One answer and the passages it was read from.
     *
     * The passages travel with the answer because a small model is sometimes wrong in a way that looks confident, and
     * a wrong number printed beside the line it came from is visibly wrong to the person reading it. The window shows
     * them under the answer; nothing else has to guess which part of the document was used.
     */
    public Answer answer(String id, String question, EngineManager engines, int maxChunks) {
        Document d = byId(id);
        if (d == null) return new Answer("", new ArrayList<String>());
        if (engines == null || engines.state() != EngineManager.State.READY) {
            return new Answer("", new ArrayList<String>());
        }
        // The model reads whole chunks: passages() is the model's view, search() is the window's. See passages().
        List<String> parts = passages(id, question, maxChunks);
        if (parts.isEmpty()) parts = d.chunks.subList(0, Math.min(maxChunks, d.chunks.size()));
        StringBuilder context = new StringBuilder();
        for (String p : parts) context.append(p).append("\n\n");
        List<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(ChatMessage.system("Answer only from the passages below. Reply in one or two short "
                + "sentences taken from them. If the passages do not answer the question, say that plainly. "
                // A small model asked for "the total" reaches for the nearest number; naming the rule was measured
                // against a bill holding three amounts within a few lines of each other.
                + "When the question asks for a total, an amount due, a sum or a count, answer with the field whose "
                + "label matches the question and quote that label with the value. If no single field matches, say "
                + "that the passages do not state it instead of choosing the closest number."));
        messages.add(ChatMessage.user("Document: " + d.name + "\n\n" + context + "\nQuestion: " + question));
        return new Answer(generateBlocking(engines, messages, DOC_TEMPERATURE, DOC_MAX_TOKENS), parts);
    }

    /** An answer and the exact passages the model was given, so the window can show where it came from. */
    public static final class Answer {
        public final String text;
        public final List<String> passages;

        public Answer(String text, List<String> passages) {
            this.text = text;
            this.passages = passages;
        }

        /**
         * The label of the line in the passages that holds the number this answer quotes, or "" when there is none.
         *
         * A small model asked for "the total" sometimes answers with a neighbouring amount. The answer cannot be made
         * right by wishing, but the label can be put beside it: "372.50 - قيمة الاستهلاك" tells the reader which line
         * was used, and a reader who asked for the total sees at once that it was not the total. Found by looking for
         * the number in the passages, so nothing here guesses.
         */
        public String label() {
            String number = longestNumber(text);
            if (number.isEmpty()) return "";
            for (String p : passages) {
                for (String line : readable(p).split("[\\n\\r]+")) {
                    if (!line.contains(number)) continue;
                    int colon = Math.max(line.indexOf(':'), line.indexOf('\u061A'));
                    if (colon > 0) return line.substring(0, colon).replaceAll("^[\\s\\-\\*\\u2022]+", "").trim();
                }
            }
            return "";
        }

        /** The longest run of digits in a piece of text, which is the amount an answer is about. */
        private static String longestNumber(String s) {
            if (s == null) return "";
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("[0-9\u0660-\u0669][0-9\u0660-\u0669.,]*").matcher(s);
            String best = "";
            while (m.find()) if (m.group().length() > best.length()) best = m.group();
            return best.replaceAll("[.,]$", "");
        }

        /** The passage without its [chunk N] label, which is bookkeeping for the model and noise for a person. */
        public static String readable(String passage) {
            if (passage == null) return "";
            int close = passage.indexOf(']');
            String body = passage.startsWith("[") && close > 0 ? passage.substring(close + 1) : passage;
            return body.trim();
        }
    }

    /**
     * Document answers are pinned, not sampled.
     *
     * At the window's default temperature of 0.7 the Lite model answered the same rent question 4,000 on one seed and
     * 135 on another, and gave three different wrong answers to the same sum in three seeds (measured 11 December
     * 2026 against the shipped 0.5B weights). A question with one right answer inside the document must not depend on
     * the seed, so this path asks for 0.0 and a short reply.
     */
    public static final double DOC_TEMPERATURE = 0.0;

    /** One or two sentences is all a document answer needs; a longer reply is the model starting to invent. */
    public static final int DOC_MAX_TOKENS = 160;

    private static String generateBlocking(EngineManager engines, List<ChatMessage> messages, double temperature,
                                          int maxTokens) {
        StringBuilder out = new StringBuilder();
        CountDownLatch done = new CountDownLatch(1);
        engines.generate(messages, temperature, maxTokens, new TokenListener() {
            @Override public void onToken(String piece) { out.append(piece); }
            @Override public void onDone(String full) { done.countDown(); }
            @Override public void onError(String message) { done.countDown(); }
        });
        try { done.await(180, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return out.toString().trim();
    }

    /** The sections of a document, from one streaming pass. An empty outline when the file is gone. */
    public DocumentOutline outline(String id) {
        Document d = byId(id);
        if (d == null) return DocumentOutline.ofText("");
        try {
            return DocumentOutline.of(java.nio.file.Paths.get(d.path));
        } catch (Exception e) {
            Log.warn("docs", "cannot outline " + d.name + ": " + e.getMessage());
            return DocumentOutline.ofText("");
        }
    }

    /** One section's text, read back without the rest of the file. */
    public String sectionText(String id, DocumentOutline.Section section) {
        Document d = byId(id);
        if (d == null || section == null) return "";
        try {
            return DocumentOutline.textOf(java.nio.file.Paths.get(d.path), section);
        } catch (Exception e) {
            return "";
        }
    }

    /** Where an answer came from, in words a person can check: the document and the section inside it. */
    public String citation(String id, DocumentOutline.Section section) {
        Document d = byId(id);
        if (d == null) return "";
        return section == null ? d.name : d.name + " - " + section.title;
    }

    /**
     * Asks the model about one section only. The passage handed over is that section's own text, so the answer cannot
     * quietly come from somewhere else in the document; the caller shows the citation beside it.
     */
    public String askInSection(String id, DocumentOutline.Section section, String question, EngineManager engines) {
        Document d = byId(id);
        if (d == null || section == null) return "";
        if (engines == null || engines.state() != EngineManager.State.READY) return "";
        String body = sectionText(id, section);
        if (body.trim().isEmpty()) return "";
        List<ChatMessage> messages = new ArrayList<ChatMessage>();
        messages.add(ChatMessage.system("Answer only from the section below. Reply in one or two short sentences "
                + "taken from it. If the section does not answer the question, say that plainly."));
        messages.add(ChatMessage.user("Document: " + d.name + "\nSection: " + section.title + "\n\n"
                + Util.ellipsis(body, 8000) + "\n\nQuestion: " + question));
        return generateBlocking(engines, messages, DOC_TEMPERATURE, DOC_MAX_TOKENS);
    }

    /** What changed between two documents, section by section. */
    public List<DocumentComparison.Change> compare(String idA, String idB) {
        Document a = byId(idA);
        Document b = byId(idB);
        if (a == null || b == null || a.id.equals(b.id)) return new ArrayList<DocumentComparison.Change>();
        try {
            return DocumentComparison.compare(java.nio.file.Paths.get(a.path), java.nio.file.Paths.get(b.path));
        } catch (Exception e) {
            Log.warn("docs", "cannot compare: " + e.getMessage());
            return new ArrayList<DocumentComparison.Change>();
        }
    }

    public long storageBytes() { return Util.dirSize(dir); }
}
