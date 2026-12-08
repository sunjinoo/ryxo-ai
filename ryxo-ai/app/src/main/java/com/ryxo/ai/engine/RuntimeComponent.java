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
    }

    public static RuntimeComponent from(Map<String, Object> m) { return new RuntimeComponent(m); }

    public String fileName() {
        int slash = url.lastIndexOf('/');
        return slash < 0 ? id : url.substring(slash + 1);
    }
}
