package com.ryxo.ai.notes;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * N-004: structured notes kept on the disk. A note has a title, named sections, tags and links to other notes.
 *
 * <p>Every note is one JSON file in the notes directory, so nothing is held only in memory and a note can be read
 * with any text editor. Search is a plain local scan: no index to go stale, no network. Export writes Markdown.
 */
public final class NoteStore {

    /** One named part of a note. */
    public static final class Section {
        public final String heading;
        public final String body;

        public Section(String heading, String body) {
            this.heading = heading == null ? "" : heading;
            this.body = body == null ? "" : body;
        }
    }

    /** One note. Ids are short and stable; the title is free text and may repeat. */
    public static final class Note {
        public String id = "";
        public String title = "";
        public final List<Section> sections = new ArrayList<Section>();
        public final List<String> tags = new ArrayList<String>();
        public final List<String> links = new ArrayList<String>();
        public String created = "";
        public String updated = "";

        /** Everything the search looks at, in one string. */
        /** The notes list shows the title, not the object. */
        @Override
        public String toString() {
            return title.isEmpty() ? "(untitled)" : title;
        }

        public String searchable() {
            StringBuilder b = new StringBuilder(title);
            for (Section s : sections) b.append('\n').append(s.heading).append('\n').append(s.body);
            for (String t : tags) b.append('\n').append(t);
            return b.toString().toLowerCase(Locale.ROOT);
        }

        public Map<String, Object> toJson() {
            List<Object> secs = new ArrayList<Object>();
            for (Section s : sections) secs.add(Json.map("heading", s.heading, "body", s.body));
            return Json.map("id", id, "title", title, "sections", secs,
                    "tags", new ArrayList<Object>(tags), "links", new ArrayList<Object>(links),
                    "created", created, "updated", updated);
        }

        public static Note fromJson(Map<String, Object> m) {
            Note n = new Note();
            n.id = Json.str(m.get("id"), "");
            n.title = Json.str(m.get("title"), "");
            for (Object o : Json.arr(m.get("sections"))) {
                Map<String, Object> s = Json.obj(o);
                n.sections.add(new Section(Json.str(s.get("heading"), ""), Json.str(s.get("body"), "")));
            }
            n.tags.addAll(Json.strList(m.get("tags")));
            n.links.addAll(Json.strList(m.get("links")));
            n.created = Json.str(m.get("created"), "");
            n.updated = Json.str(m.get("updated"), "");
            return n;
        }
    }

    private final Path dir;

    public NoteStore(Path dir) {
        this.dir = dir;
    }

    public Path directory() { return dir; }

    private void ensure() throws IOException {
        if (!Files.isDirectory(dir)) Files.createDirectories(dir);
    }

    private Path fileFor(String id) { return dir.resolve(Util.safeName(id) + ".json"); }

    /** Creates and saves an empty note with a title. */
    public Note create(String title) throws IOException {
        ensure();
        Note n = new Note();
        n.id = Util.shortId();
        n.title = title == null ? "" : title.trim();
        String now = Util.nowIso();
        n.created = now;
        n.updated = now;
        return save(n);
    }

    /** Writes the note back and stamps the update time. */
    public Note save(Note n) throws IOException {
        ensure();
        if (n.id == null || n.id.isEmpty()) n.id = Util.shortId();
        if (n.created == null || n.created.isEmpty()) n.created = Util.nowIso();
        n.updated = Util.nowIso();
        Util.writeText(fileFor(n.id), Json.pretty(n.toJson()));
        return n;
    }

    public Note get(String id) throws IOException {
        Path p = fileFor(id);
        if (!Files.isRegularFile(p)) return null;
        return Note.fromJson(Json.parseObject(Util.readText(p)));
    }

    /** Every note, newest change first. */
    public List<Note> all() throws IOException {
        List<Note> out = new ArrayList<Note>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.json")) {
            for (Path p : stream) {
                try {
                    out.add(Note.fromJson(Json.parseObject(Util.readText(p))));
                } catch (RuntimeException ignored) {
                    // A file that is not a note is left alone rather than deleted: it may be someone else's.
                }
            }
        }
        out.sort(new Comparator<Note>() {
            public int compare(Note a, Note b) {
                return b.updated.compareTo(a.updated);
            }
        });
        return out;
    }

    /** Case-insensitive search over titles, section headings, section text and tags. Empty query returns all. */
    public List<Note> search(String query) throws IOException {
        List<Note> out = new ArrayList<Note>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        for (Note n : all()) {
            if (q.isEmpty() || n.searchable().contains(q)) out.add(n);
        }
        return out;
    }

    public boolean delete(String id) throws IOException {
        return Files.deleteIfExists(fileFor(id));
    }

    /** Adds a section to a note and saves it. */
    public Note addSection(Note n, String heading, String body) throws IOException {
        n.sections.add(new Section(heading, body));
        return save(n);
    }

    /** Links one note to another. The link is stored on the note it was added to, and the pair is reported. */
    public Note link(Note from, Note to) throws IOException {
        if (to == null || to.id.equals(from.id)) return from;
        if (!from.links.contains(to.id)) from.links.add(to.id);
        return save(from);
    }

    /** The Markdown for one note: title, tags, sections, links. */
    public String exportMarkdown(Note n) {
        StringBuilder b = new StringBuilder();
        b.append("# ").append(n.title.isEmpty() ? "Untitled note" : n.title).append("\n\n");
        if (!n.tags.isEmpty()) {
            b.append("Tags: ");
            for (int i = 0; i < n.tags.size(); i++) {
                if (i > 0) b.append(", ");
                b.append(n.tags.get(i));
            }
            b.append("\n\n");
        }
        for (Section s : n.sections) {
            if (!s.heading.isEmpty()) b.append("## ").append(s.heading).append("\n\n");
            if (!s.body.isEmpty()) b.append(s.body).append("\n\n");
        }
        if (!n.links.isEmpty()) {
            b.append("Links: ");
            for (int i = 0; i < n.links.size(); i++) {
                if (i > 0) b.append(", ");
                b.append(n.links.get(i));
            }
            b.append("\n");
        }
        return b.toString();
    }

    /** Writes the Markdown of one note into a directory and returns the file it wrote. */
    public Path export(Note n, Path into) throws IOException {
        if (!Files.isDirectory(into)) Files.createDirectories(into);
        String name = Util.safeName(n.title.isEmpty() ? n.id : n.title);
        Path out = into.resolve(name + ".md");
        Util.writeText(out, exportMarkdown(n));
        return out;
    }

    /** A quick count by tag, for the notes list. */
    public Map<String, Integer> tagCounts() throws IOException {
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        for (Note n : all()) {
            for (String t : n.tags) {
                Integer was = counts.get(t);
                counts.put(t, was == null ? 1 : was + 1);
            }
        }
        return counts;
    }
}
