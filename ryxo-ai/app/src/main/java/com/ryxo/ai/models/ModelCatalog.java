package com.ryxo.ai.models;

import com.ryxo.ai.core.Json;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ModelCatalog {
    private final List<ModelSpec> models = new ArrayList<ModelSpec>();
    private final String verifiedOn;
    private final String note;

    private ModelCatalog(String verifiedOn, String note) {
        this.verifiedOn = verifiedOn;
        this.note = note;
    }

    public static ModelCatalog load() {
        try (InputStream in = ModelCatalog.class.getResourceAsStream("/models.json")) {
            if (in == null) throw new IllegalStateException("models.json missing from resources");
            return fromJson(Json.parseObject(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("cannot read models.json: " + e.getMessage(), e);
        }
    }

    public static ModelCatalog fromJson(Map<String, Object> root) {
        ModelCatalog c = new ModelCatalog(Json.str(root.get("verified_on"), ""), Json.str(root.get("note"), ""));
        for (Object o : Json.arr(root.get("models"))) {
            Map<String, Object> m = Json.obj(o);
            List<ModelFile> files = new ArrayList<ModelFile>();
            for (Object fo : Json.arr(m.get("files"))) {
                Map<String, Object> f = Json.obj(fo);
                files.add(new ModelFile(Json.str(f.get("name"), ""), Json.str(f.get("url"), ""),
                        Json.lng(f.get("bytes"), 0), Json.str(f.get("sha256"), "")));
            }
            c.models.add(new ModelSpec(
                    Json.str(m.get("id"), ""),
                    Json.str(m.get("level"), ""),
                    Json.str(m.get("name"), ""),
                    Json.str(m.get("quantization"), ""),
                    Json.str(m.get("repo"), ""),
                    Json.str(m.get("repo_revision"), ""),
                    Json.str(m.get("license"), ""),
                    Json.str(m.get("license_url"), ""),
                    Json.str(m.get("languages_source"), ""),
                    files,
                    Json.lng(m.get("total_bytes"), 0),
                    Json.i(m.get("context_tokens"), 4096),
                    Json.strList(m.get("languages")),
                    Json.bool(m.get("sharded"), files.size() > 1),
                    Json.bool(m.get("image_input"), false),
                    Json.str(m.get("verified_on"), ""),
                    Json.str(m.get("verified_against"), ""),
                    Json.str(m.get("recommended_for"), "")));
        }
        return c;
    }

    /**
     * Adds a model that did not come from models.json - one the user pointed at on disk.
     *
     * The catalogue is a list of models this build knows about, not a list of models it permits: an imported spec goes
     * in beside the shipped ones and every page treats it the same way. A second import of the same file replaces the
     * first rather than adding a duplicate.
     */
    public void add(ModelSpec spec) {
        if (spec == null) return;
        models.removeIf(m -> m.id.equals(spec.id));
        models.add(spec);
    }

    public List<ModelSpec> all() { return new ArrayList<ModelSpec>(models); }
    public int size() { return models.size(); }
    public String verifiedOn() { return verifiedOn; }
    public String note() { return note; }

    public ModelSpec byId(String id) {
        for (ModelSpec s : models) if (s.id.equals(id)) return s;
        return null;
    }

    public ModelSpec byLevel(String level) {
        for (ModelSpec s : models) if (s.level.equals(level)) return s;
        return null;
    }

    public ModelSpec byName(String name) {
        for (ModelSpec s : models) if (s.name.equalsIgnoreCase(name)) return s;
        return null;
    }
}
