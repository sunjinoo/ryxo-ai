package com.ryxo.ai.chat;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the assistant answers to, and in which language, kept in a file rather than in the code.
 *
 * The name is not here. Who the assistant is follows the voice the user selected, so a female voice is Lisa and a
 * male voice is Alex, and that is decided in one place, {@link Persona}. What this file holds is the part that is the
 * user's to set: the wake words the microphone listens for, which voice profile each one speaks with, and the
 * languages the product can be spoken to in. Adding a wake word or a language is editing data, not the build.
 */
public final class Personas {

    /** One wake entry: what is said, the voice profile it selects, and the language it is said in. */
    public static final class Entry {
        public final String id;
        public final String wakeWord;
        public final String voiceProfile;
        public final String language;

        Entry(String id, String wakeWord, String voiceProfile, String language) {
            this.id = id;
            this.wakeWord = wakeWord;
            this.voiceProfile = voiceProfile;
            this.language = language;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", id);
            m.put("wakeWord", wakeWord);
            m.put("voiceProfile", voiceProfile);
            m.put("language", language);
            return m;
        }

        static Entry fromMap(Map<String, Object> m) {
            return new Entry(Json.str(m.get("id"), ""), Json.str(m.get("wakeWord"), ""),
                    Json.str(m.get("voiceProfile"), ""), Json.str(m.get("language"), "ar-EG"));
        }
    }

    private final Path file;

    public Personas(Path file) {
        this.file = file;
    }

    public Path file() { return file; }

    /** Writes the starting entries the first time it runs: one wake word per assistant voice, two languages. */
    public void ensureDefaults() {
        if (file != null && Files.exists(file)) return;
        List<Object> entries = new ArrayList<Object>();
        // The default voice ids are read from the component record, not from the voice package: the editions without
        // the voice stack carry no voice classes at all, and naming one here would stop those editions from building.
        entries.add(new Entry("lisa", "ليزا", defaultVoice("female"), "ar-EG").toMap());
        entries.add(new Entry("alex", "أليكس", defaultVoice("male"), "ar-EG").toMap());
        List<Object> languages = new ArrayList<Object>();
        languages.add(language("ar-EG", "Egyptian Arabic", "العامية المصرية"));
        languages.add(language("en", "English", "English"));
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("wake", entries);
        root.put("languages", languages);
        root.put("active", "lisa");
        write(root);
    }

    /** The first voice of that gender recorded in runtimes.json, or an empty string when the record has none. */
    private static String defaultVoice(String gender) {
        try {
            for (com.ryxo.ai.engine.RuntimeComponent c : com.ryxo.ai.engine.RuntimeCatalog.load().voiceModels()) {
                if (gender.equals(c.gender)) return c.id;
            }
        } catch (RuntimeException ignored) {
        }
        return "";
    }

    private static Map<String, Object> language(String id, String name, String nativeName) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("name", name);
        m.put("nativeName", nativeName);
        return m;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> raw() {
        if (file == null || !Files.exists(file)) return new LinkedHashMap<String, Object>();
        try {
            Object parsed = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (parsed instanceof Map) return (Map<String, Object>) parsed;
        } catch (IOException e) {
            Log.warn("personas", "the wake word file could not be read: " + e.getMessage());
        }
        return new LinkedHashMap<String, Object>();
    }

    private void write(Map<String, Object> root) {
        if (file == null) return;
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, Json.write(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Log.warn("personas", "the wake word file could not be written: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public List<Entry> list() {
        List<Entry> out = new ArrayList<Entry>();
        Object v = raw().get("wake");
        if (v instanceof List) {
            for (Object o : (List<Object>) v) if (o instanceof Map) out.add(Entry.fromMap((Map<String, Object>) o));
        }
        return out;
    }

    /** Every wake word the microphone should listen for, in the order the file gives them. */
    public List<String> phrases() {
        List<String> out = new ArrayList<String>();
        for (Entry e : list()) if (e.wakeWord != null && !e.wakeWord.isBlank()) out.add(e.wakeWord);
        return out;
    }

    /** The entry a matched phrase belongs to, so the voice and language can follow what was said. */
    public Entry forPhrase(String phrase) {
        if (phrase == null) return null;
        String wanted = phrase.trim().toLowerCase(Locale.ROOT);
        for (Entry e : list()) {
            if (e.wakeWord != null && e.wakeWord.trim().toLowerCase(Locale.ROOT).equals(wanted)) return e;
        }
        return null;
    }

    public String activeId() {
        return Json.str(raw().get("active"), list().isEmpty() ? "" : list().get(0).id);
    }

    public void setActive(String id) {
        Map<String, Object> root = raw();
        root.put("active", id);
        write(root);
    }

    /** Adds a wake word. Nothing is limited to the two that ship. */
    public Entry add(String wakeWord, String voiceProfile, String language) {
        String id = wakeWord == null || wakeWord.isBlank()
                ? "wake-" + System.currentTimeMillis()
                : wakeWord.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\u0600-\\u06FF]+", "-");
        Entry entry = new Entry(id, wakeWord == null ? "" : wakeWord.trim(),
                voiceProfile == null ? "" : voiceProfile, language == null ? "ar-EG" : language);
        Map<String, Object> root = raw();
        @SuppressWarnings("unchecked")
        List<Object> existing = root.get("wake") instanceof List ? (List<Object>) root.get("wake") : new ArrayList<Object>();
        existing.add(entry.toMap());
        root.put("wake", existing);
        write(root);
        return entry;
    }

    @SuppressWarnings("unchecked")
    public boolean remove(String id) {
        Map<String, Object> root = raw();
        List<Object> existing = root.get("wake") instanceof List ? (List<Object>) root.get("wake") : new ArrayList<Object>();
        for (int i = 0; i < existing.size(); i++) {
            if (existing.get(i) instanceof Map && id.equals(Json.str(((Map<String, Object>) existing.get(i)).get("id"), ""))) {
                existing.remove(i);
                root.put("wake", existing);
                write(root);
                return true;
            }
        }
        return false;
    }

    public List<String> languageIds() {
        List<String> out = new ArrayList<String>();
        Object v = raw().get("languages");
        if (v instanceof List) {
            for (Object o : (List<Object>) v) if (o instanceof Map) out.add(Json.str(((Map<String, Object>) o).get("id"), ""));
        }
        return out;
    }
}
