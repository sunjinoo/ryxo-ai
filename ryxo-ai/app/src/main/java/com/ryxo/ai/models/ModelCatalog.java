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
            ModelSpec s = specFromJson(Json.obj(o));
            if (s != null) c.models.add(s);
        }
        return c;
    }

    /** One entry, read the same way whether it came from the bundled catalogue or the owner's own imports. */
    public static ModelSpec specFromJson(Map<String, Object> m) {
        if (m == null) return null;
        List<ModelFile> files = new ArrayList<ModelFile>();
        for (Object fo : Json.arr(m.get("files"))) {
            Map<String, Object> f = Json.obj(fo);
            files.add(new ModelFile(Json.str(f.get("name"), ""), Json.str(f.get("url"), ""),
                    Json.lng(f.get("bytes"), 0), Json.str(f.get("sha256"), "")));
        }
        return new ModelSpec(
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
                Json.str(m.get("mmproj"), ""),
                Json.str(m.get("verified_on"), ""),
                Json.str(m.get("verified_against"), ""),
                Json.str(m.get("recommended_for"), ""));
    }

    /**
     * The same catalogue with the owner's imported models added at the end. The bundled entries keep their order, so
     * every level still resolves to the shipped engine and an import can never quietly become a default.
     */
    public ModelCatalog plus(List<ModelSpec> extra) {
        ModelCatalog c = new ModelCatalog(verifiedOn, note);
        c.models.addAll(models);
        if (extra != null) {
            for (ModelSpec s : extra) if (s != null && byIdIn(c.models, s.id) == null) c.models.add(s);
        }
        return c;
    }

    private static ModelSpec byIdIn(List<ModelSpec> list, String id) {
        for (ModelSpec s : list) if (s.id.equals(id)) return s;
        return null;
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
