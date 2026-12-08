package com.ryxo.ai.kb;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.docs.DocumentService;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Local knowledge: the files and folders the user approved, split into passages and searched with BM25. Answers cite
 * the file and passage they came from. Nothing here talks to a network.
 */
public final class KnowledgeBase {

    public static final class Source {
        public String path;
        public String kind;
        public String added;
        public int files;
        public int passages;
        public String error = "";
    }

    public static final class Passage {
        public String source;
        public String file;
        public int index;
        public String text;
        public String sha256;
    }

    public static final class Hit {
        public final Passage passage;
        public final double score;

        Hit(Passage p, double s) { this.passage = p; this.score = s; }

        public String citation() {
            return passage.file + " #" + (passage.index + 1);
        }
    }

    private final Path dir;
    private final DocumentService documents;
    private final List<Source> sources = new ArrayList<Source>();
    private final List<Passage> passages = new ArrayList<Passage>();
    private final Map<String, Map<String, Integer>> termFreq = new HashMap<String, Map<String, Integer>>();
    private final Map<String, Integer> docFreq = new HashMap<String, Integer>();
    private double avgLength = 1;

    public KnowledgeBase(Path dir, DocumentService documents) {
        this.dir = dir;
        this.documents = documents;
        try { Files.createDirectories(dir); } catch (IOException e) { Log.error("kb", "cannot create knowledge dir", e); }
        load();
    }

    public synchronized void load() {
        sources.clear();
        passages.clear();
        Path index = dir.resolve("index.json");
        if (!Files.exists(index)) return;
        try {
            Map<String, Object> root = Json.parseObject(Util.readText(index));
            for (Object o : Json.arr(root.get("sources"))) {
                Map<String, Object> m = Json.obj(o);
                Source s = new Source();
                s.path = Json.str(m.get("path"), "");
                s.kind = Json.str(m.get("kind"), "file");
                s.added = Json.str(m.get("added"), "");
                s.files = Json.i(m.get("files"), 0);
                s.passages = Json.i(m.get("passages"), 0);
                s.error = Json.str(m.get("error"), "");
                sources.add(s);
            }
            for (Object o : Json.arr(root.get("passages"))) {
                Map<String, Object> m = Json.obj(o);
                Passage p = new Passage();
                p.source = Json.str(m.get("source"), "");
                p.file = Json.str(m.get("file"), "");
                p.index = Json.i(m.get("index"), 0);
                p.text = Json.str(m.get("text"), "");
                p.sha256 = Json.str(m.get("sha256"), "");
                passages.add(p);
            }
            rebuildIndex();
        } catch (Exception e) {
            Log.warn("kb", "knowledge index unreadable: " + e.getMessage());
        }
    }

    private synchronized void save() {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        List<Object> src = new ArrayList<Object>();
        for (Source s : sources) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("path", s.path);
            m.put("kind", s.kind);
            m.put("added", s.added);
            m.put("files", s.files);
            m.put("passages", s.passages);
            if (s.error != null && !s.error.isEmpty()) m.put("error", s.error);
            src.add(m);
        }
        root.put("sources", src);
        List<Object> ps = new ArrayList<Object>();
        for (Passage p : passages) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("source", p.source);
            m.put("file", p.file);
            m.put("index", p.index);
            m.put("text", p.text);
            m.put("sha256", p.sha256);
            ps.add(m);
        }
        root.put("passages", ps);
        try {
            Util.writeText(dir.resolve("index.json"), Json.pretty(root));
        } catch (IOException e) {
            Log.error("kb", "cannot save knowledge index", e);
        }
    }

    private void rebuildIndex() {
        termFreq.clear();
        docFreq.clear();
        long total = 0;
        for (Passage p : passages) {
            Map<String, Integer> tf = new HashMap<String, Integer>();
            for (String term : terms(p.text)) tf.merge(term, 1, Integer::sum);
            termFreq.put(key(p), tf);
            for (String t : tf.keySet()) docFreq.merge(t, 1, Integer::sum);
            total += tf.size();
        }
        avgLength = passages.isEmpty() ? 1 : Math.max(1, (double) total / passages.size());
    }

    private static String key(Passage p) { return p.file + "#" + p.index; }

    private static List<String> terms(String text) {
        List<String> out = new ArrayList<String>();
        for (String w : text.toLowerCase().split("[^\\p{L}\\p{N}]+")) {
            if (w.length() >= 2) out.add(w);
        }
        return out;
    }

    /** Adds a file or a folder. Folders are walked one level deep by extension so a huge tree cannot be swept by accident. */
    public synchronized Source addSource(Path path) throws IOException {
        Source s = new Source();
        s.path = path.toAbsolutePath().toString();
        s.kind = Files.isDirectory(path) ? "folder" : "file";
        s.added = Util.nowIso();
        List<Path> files = new ArrayList<Path>();
        if (Files.isDirectory(path)) {
            try (var stream = Files.list(path)) {
                for (Path p : (Iterable<Path>) stream::iterator) {
                    if (Files.isRegularFile(p) && documents.canRead(p)) files.add(p);
                }
            }
        } else if (documents.canRead(path)) {
            files.add(path);
        }
        files.sort(Comparator.comparing(Path::toString));
        int count = 0;
        Set<String> known = new LinkedHashSet<String>();
        for (Passage p : passages) known.add(p.sha256 + "|" + p.file);
        for (Path f : files) {
            try {
                DocumentService.Document doc = documents.importFile(f);
                boolean duplicate = false;
                for (String k : known) if (k.startsWith(doc.sha256 + "|")) duplicate = true;
                if (duplicate) continue;
                for (int i = 0; i < doc.chunks.size(); i++) {
                    Passage p = new Passage();
                    p.source = s.path;
                    p.file = f.getFileName().toString();
                    p.index = i;
                    p.text = doc.chunks.get(i);
                    p.sha256 = doc.sha256;
                    passages.add(p);
                }
                count++;
            } catch (IOException e) {
                s.error = s.error + (s.error.isEmpty() ? "" : "; ") + f.getFileName() + ": " + e.getMessage();
            }
        }
        s.files = count;
        s.passages = passages.size();
        sources.add(s);
        rebuildIndex();
        save();
        return s;
    }

    public synchronized void removeSource(String path) {
        sources.removeIf(s -> s.path.equals(path));
        passages.removeIf(p -> p.source.equals(path));
        rebuildIndex();
        save();
    }

    public synchronized void reindex() {
        passages.clear();
        List<Source> copy = new ArrayList<Source>(sources);
        sources.clear();
        for (Source s : copy) {
            try {
                addSource(Path.of(s.path));
            } catch (IOException e) {
                Log.warn("kb", "reindex failed for " + s.path + ": " + e.getMessage());
            }
        }
        rebuildIndex();
        save();
    }

    public List<Source> sources() { return new ArrayList<Source>(sources); }

    public int passageCount() { return passages.size(); }

    public long storageBytes() { return Util.dirSize(dir); }

    /** BM25 over the passages. Deterministic, local, and cheap enough to run on every message. */
    public synchronized List<Hit> search(String query, int max) {
        List<Hit> hits = new ArrayList<Hit>();
        if (query == null || query.trim().isEmpty() || passages.isEmpty()) return hits;
        List<String> qs = new ArrayList<String>(new LinkedHashSet<String>(terms(query)));
        double k1 = 1.4, b = 0.75;
        int n = passages.size();
        for (Passage p : passages) {
            Map<String, Integer> tf = termFreq.get(key(p));
            if (tf == null) continue;
            double score = 0;
            for (String q : qs) {
                Integer f = tf.get(q);
                if (f == null) continue;
                int df = docFreq.getOrDefault(q, 0);
                double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
                double len = Math.max(1, tf.size());
                score += idf * (f * (k1 + 1)) / (f + k1 * (1 - b + b * len / avgLength));
            }
            if (score > 0) hits.add(new Hit(p, score));
        }
        hits.sort(Comparator.comparingDouble((Hit h) -> h.score).reversed());
        return hits.size() > max ? new ArrayList<Hit>(hits.subList(0, max)) : hits;
    }

    /** Passages formatted for the model prompt, each one labelled with its file so the answer can cite it. */
    public List<String> snippetsFor(String query, int max) {
        List<String> out = new ArrayList<String>();
        for (Hit h : search(query, max)) {
            out.add("[" + h.citation() + "] " + Util.ellipsis(h.passage.text, 700));
        }
        return out;
    }
}
