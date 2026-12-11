package com.ryxo.ai.engine;

import com.ryxo.ai.core.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A runtime or speech-model component the application can fetch, with the publisher's size and checksum. */
public final class RuntimeComponent {
    public final String id;
    public final String kind;
    public final String platform;
    public final String version;
    public final String url;
    public final long bytes;
    public final String sha256;
    public final String archive;
    public final String binary;
    public final String project;
    public final String license;
    public final String note;
    public final String quality;
    public final String repo;
    /** A voice's own facts: who it is, whether it is a woman's or a man's voice, and the languages it reads. */
    public final String displayName;
    public final String displayNameAr;
    public final String gender;
    public final java.util.List<String> languages;
    public final String locale;
    public final int sampleRate;
    public final String configUrl;
    public final long configBytes;
    public final String configSha256;

    private RuntimeComponent(Map<String, Object> m) {
        this.id = Json.str(m.get("id"), "");
        this.kind = Json.str(m.get("kind"), "");
        this.platform = Json.str(m.get("platform"), "");
        this.version = Json.str(m.get("version"), "");
        this.url = Json.str(m.get("url"), "");
        this.bytes = Json.lng(m.get("bytes"), 0);
        this.sha256 = Json.str(m.get("sha256"), "");
        this.archive = Json.str(m.get("archive"), "");
        this.binary = Json.str(m.get("binary"), "");
        this.project = Json.str(m.get("project"), "");
        this.license = Json.str(m.get("license"), "");
        this.note = Json.str(m.get("note"), "");
        this.quality = Json.str(m.get("quality"), "");
        this.repo = Json.str(m.get("repo"), "");
        this.displayName = Json.str(m.get("name"), "");
        this.displayNameAr = Json.str(m.get("name_ar"), "");
        this.gender = Json.str(m.get("gender"), "");
        this.languages = Json.strList(m.get("languages"));
        this.locale = Json.str(m.get("locale"), "");
        this.sampleRate = Json.i(m.get("sample_rate"), 0);
        this.configUrl = Json.str(m.get("config_url"), "");
        this.configBytes = Json.lng(m.get("config_bytes"), 0);
        this.configSha256 = Json.str(m.get("config_sha256"), "");
    }

    /** True when this voice reads the given language ("ar", "en", or a full code such as "ar_EG"). */
    public boolean reads(String languageCode) {
        if (languageCode == null || languageCode.isEmpty()) return !languages.isEmpty();
        String family = languageCode.toLowerCase(java.util.Locale.ROOT).split("[-_]")[0];
        for (String l : languages) if (l.equalsIgnoreCase(family)) return true;
        return false;
    }

    public String languagesText() {
        StringBuilder b = new StringBuilder();
        for (String l : languages) {
            if (b.length() > 0) b.append(", ");
            b.append(l.equals("ar") ? "Arabic" : l.equals("en") ? "English" : l);
        }
        return b.toString();
    }

    public static RuntimeComponent from(Map<String, Object> m) { return new RuntimeComponent(m); }

    public String fileName() {
        int slash = url.lastIndexOf('/');
        return slash < 0 ? id : url.substring(slash + 1);
    }
}
