package com.ryxo.ai.voice;

import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeComponent;

import java.util.ArrayList;
import java.util.List;

/**
 * The eight voices Lisa can speak with: four women and four men, each one a separate recorded voice with its own
 * model, its own publisher and its own licence.
 *
 * This used to be six names for one voice at six speeds. A pace is not a voice, and calling six paces six voices was
 * a claim the build could not keep. Now every entry here is a different speaker, downloaded on its own, and every
 * entry says which languages it reads. Three read Arabic and five read English; a voice that cannot read Arabic says
 * so where it is chosen, instead of being handed Arabic text and making noise.
 *
 * The list is read from /runtimes.json, the same record the installer and the site read, so a voice cannot appear
 * here with a size, a checksum or a licence that was not published with it.
 */
public final class VoiceProfile {

    public final String id;
    public final String name;
    public final String nameAr;
    public final String description;
    /** Who this voice is: "female" speaks as Lisa, "male" as Alex. */
    public final String persona;
    /** The languages this voice really reads, as language families: "ar", "en". */
    public final List<String> languages;
    public final String locale;
    public final String quality;
    public final long bytes;
    public final String license;
    /** The component id in runtimes.json that carries this voice's files. */
    public final String componentId;
    /** The system voice this falls back to when nothing is downloaded: espeak language, or a name for the OS voice. */
    public final String preferredVoice;
    /** Pace and pitch are for the operating system's own voice, which is the only engine that takes them. */
    public final int wordsPerMinute;
    public final int pitch;

    private VoiceProfile(String id, String name, String nameAr, String description, String persona,
                         List<String> languages, String locale, String quality, long bytes, String license,
                         String componentId, String preferredVoice, int wordsPerMinute, int pitch) {
        this.id = id;
        this.name = name;
        this.nameAr = nameAr;
        this.description = description;
        this.persona = persona;
        this.languages = List.copyOf(languages);
        this.locale = locale;
        this.quality = quality;
        this.bytes = bytes;
        this.license = license;
        this.componentId = componentId;
        this.preferredVoice = preferredVoice;
        this.wordsPerMinute = wordsPerMinute;
        this.pitch = pitch;
    }

    /** True when this voice can read the given language ("ar", "en", "ar_EG"). */
    public boolean reads(String languageCode) {
        if (languageCode == null || languageCode.isEmpty()) return !languages.isEmpty();
        String family = languageCode.toLowerCase(java.util.Locale.ROOT).split("[-_]")[0];
        for (String l : languages) if (l.equalsIgnoreCase(family)) return true;
        return false;
    }

    /** "Arabic", "English", or "Arabic, English" - the words the page shows for what this voice can read. */
    public String languagesText() {
        StringBuilder b = new StringBuilder();
        for (String l : languages) {
            if (b.length() > 0) b.append(", ");
            b.append(l.equals("ar") ? "Arabic" : l.equals("en") ? "English" : l);
        }
        return b.toString();
    }

    public boolean female() { return "female".equals(persona); }

    public static final List<VoiceProfile> ALL = load();

    private static List<VoiceProfile> load() {
        List<VoiceProfile> out = new ArrayList<VoiceProfile>();
        try {
            for (RuntimeComponent c : RuntimeCatalog.load().voiceModels()) {
                String family = c.languages.isEmpty() ? "" : c.languages.get(0);
                out.add(new VoiceProfile(c.id, c.displayName, c.displayNameAr, c.note, c.gender, c.languages,
                        c.locale, c.quality, c.bytes, c.license, c.id,
                        family.equals("ar") ? "arabic" : "english", 168, 52));
            }
        } catch (RuntimeException e) {
            // A build without the catalogue has no voices rather than a crash: the page says so and the system voice
            // still speaks, which is the same behaviour as a machine that has downloaded nothing yet.
            out.clear();
        }
        return List.copyOf(out);
    }

    public static VoiceProfile byId(String id) {
        for (VoiceProfile p : ALL) if (p.id.equals(id)) return p;
        return ALL.isEmpty() ? null : ALL.get(0);
    }

    /** The voice a fresh install speaks with: a woman reading Arabic, because the assistant answers in Arabic first. */
    public static String defaultId() { return ALL.isEmpty() ? "" : ALL.get(0).id; }

    public static List<VoiceProfile> women() {
        List<VoiceProfile> out = new ArrayList<VoiceProfile>();
        for (VoiceProfile p : ALL) if (p.female()) out.add(p);
        return out;
    }

    public static List<VoiceProfile> men() {
        List<VoiceProfile> out = new ArrayList<VoiceProfile>();
        for (VoiceProfile p : ALL) if (!p.female()) out.add(p);
        return out;
    }

    /** The first voice that reads this language, or null when the set has none. */
    public static VoiceProfile firstReading(String languageCode) {
        for (VoiceProfile p : ALL) if (p.reads(languageCode)) return p;
        return null;
    }
}
