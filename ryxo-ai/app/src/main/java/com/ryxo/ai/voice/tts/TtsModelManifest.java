package com.ryxo.ai.voice.tts;

import java.util.ArrayList;
import java.util.List;

/**
 * The Egyptian Arabic speech model, recorded the same way RYXO Desktop records it so both products use one voice
 * stack: the NAMAA Egyptian fine-tune supplies the speech transformer and the rest of the pipeline comes from the
 * Chatterbox base repository the publisher names. Both are MIT, and every file is attributed to its own repository.
 */
public final class TtsModelManifest {

    public final String id;
    public final String name;
    public final String revision;
    public final String sourceUrl;
    public final String baseModel;
    public final String license;
    public final boolean commercialUse;
    public final String runtime;
    public final List<TtsComponent> components;
    public final List<String> openQuestions;

    public TtsModelManifest(String id, String name, String revision, String sourceUrl, String baseModel,
                            String license, boolean commercialUse, String runtime, List<TtsComponent> components,
                            List<String> openQuestions) {
        this.id = id;
        this.name = name;
        this.revision = revision;
        this.sourceUrl = sourceUrl;
        this.baseModel = baseModel;
        this.license = license;
        this.commercialUse = commercialUse;
        this.runtime = runtime;
        this.components = components;
        this.openQuestions = openQuestions;
    }

    /** Reads the model from app/resources/tts.json, so the manifest, the installer and the site share one record. */
    public static TtsModelManifest namaa() {
        try (java.io.InputStream in = TtsModelManifest.class.getResourceAsStream("/tts.json")) {
            if (in == null) throw new IllegalStateException("tts.json missing from resources");
            java.util.Map<String, Object> root = com.ryxo.ai.core.Json.parseObject(
                    new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            List<TtsComponent> files = new ArrayList<TtsComponent>();
            for (Object o : com.ryxo.ai.core.Json.arr(root.get("components"))) {
                java.util.Map<String, Object> c = com.ryxo.ai.core.Json.obj(o);
                files.add(new TtsComponent(com.ryxo.ai.core.Json.str(c.get("name"), ""),
                        com.ryxo.ai.core.Json.str(c.get("remote_name"), ""),
                        com.ryxo.ai.core.Json.str(c.get("repo"), ""),
                        com.ryxo.ai.core.Json.str(c.get("revision"), ""),
                        com.ryxo.ai.core.Json.lng(c.get("bytes"), 0),
                        com.ryxo.ai.core.Json.str(c.get("sha256"), ""),
                        Boolean.TRUE.equals(c.get("required"))));
            }
            List<String> open = new ArrayList<String>();
            for (Object o : com.ryxo.ai.core.Json.arr(root.get("open_questions"))) open.add(String.valueOf(o));
            return new TtsModelManifest(com.ryxo.ai.core.Json.str(root.get("id"), "namaa-egyptian-tts"),
                    com.ryxo.ai.core.Json.str(root.get("name"), "NAMAA Egyptian Arabic speech"),
                    com.ryxo.ai.core.Json.str(root.get("revision"), ""),
                    com.ryxo.ai.core.Json.str(root.get("source_url"), ""),
                    com.ryxo.ai.core.Json.str(root.get("base_model"), ""),
                    com.ryxo.ai.core.Json.str(root.get("license"), "MIT"),
                    Boolean.TRUE.equals(root.get("commercial_use")),
                    com.ryxo.ai.core.Json.str(root.get("runtime"), ""), files, open);
        } catch (Exception e) {
            throw new IllegalStateException("cannot read tts.json: " + e.getMessage(), e);
        }
    }

    public long totalBytes() {
        long t = 0;
        for (TtsComponent c : components) t += c.bytes;
        return t;
    }
}
