package com.ryxo.ai.editions;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The one capability registry. Infinity is the master build and carries every capability; Max and Lite are the
 * same code with capabilities removed. Nothing may exist in a lower edition and be missing from the master.
 */
public final class EditionRegistry {

    public static final class Edition {
        public final String id;
        public final String name;
        public final String tagline;
        public final String description;
        public final String limit;
        public final List<String> features;
        public final Set<String> capabilities = new LinkedHashSet<String>();
        public final List<String> components;
        /** The model level this edition installs, named here so the installer, the page and the build record agree. */
        public final String modelLevel;

        Edition(String id, String name, String tagline, String description, String limit,
                List<String> features, List<String> components, String modelLevel) {
            this.id = id;
            this.name = name;
            this.tagline = tagline;
            this.description = description;
            this.limit = limit;
            this.features = features;
            this.components = components;
            this.modelLevel = modelLevel == null ? "" : modelLevel;
        }

        public boolean has(String capability) { return capabilities.contains(capability); }
    }

    private final Map<String, Edition> editions = new LinkedHashMap<String, Edition>();
    private final Map<String, String> capabilityDocs = new LinkedHashMap<String, String>();
    private final String masterId;
    private String activeId;

    private EditionRegistry(String masterId) { this.masterId = masterId; }

    public static EditionRegistry load(String activeEdition) {
        InputStream in = EditionRegistry.class.getResourceAsStream("/editions.json");
        if (in == null) throw new IllegalStateException("editions.json missing from resources");
        String text;
        try {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("cannot read editions.json", e);
        }
        return fromJson(Json.parseObject(text), activeEdition);
    }

    public static EditionRegistry fromJson(Map<String, Object> root, String activeEdition) {
        String master = Json.str(root.get("master"), "infinity");
        EditionRegistry reg = new EditionRegistry(master);
        Map<String, Object> caps = Json.obj(root.get("capabilities"));
        for (Map.Entry<String, Object> e : caps.entrySet()) {
            reg.capabilityDocs.put(e.getKey(), Json.str(e.getValue(), ""));
        }
        Set<String> masterCaps = new LinkedHashSet<String>(reg.capabilityDocs.keySet());
        for (Object o : Json.arr(root.get("editions"))) {
            Map<String, Object> m = Json.obj(o);
            String id = Json.str(m.get("id"), "");
            Edition ed = new Edition(id,
                    Json.str(m.get("name"), id),
                    Json.str(m.get("tagline"), ""),
                    Json.str(m.get("description"), ""),
                    Json.str(m.get("limit"), ""),
                    Json.strList(m.get("features")),
                    Json.strList(m.get("components")),
                    Json.str(m.get("model_level"), ""));
            if (id.equals(master)) {
                ed.capabilities.addAll(masterCaps);
            } else {
                Set<String> kept = new LinkedHashSet<String>(masterCaps);
                for (String removed : Json.strList(m.get("removes"))) kept.remove(removed);
                for (String added : Json.strList(m.get("capabilities_added"))) kept.add(added);
                ed.capabilities.addAll(kept);
            }
            reg.editions.put(id, ed);
        }
        reg.activeId = (activeEdition != null && reg.editions.containsKey(activeEdition)) ? activeEdition : master;
        List<String> problems = reg.validate();
        for (String p : problems) Log.warn("editions", p);
        return reg;
    }

    /** Returns the invariant problems; empty means the registry is consistent. */
    public List<String> validate() {
        List<String> problems = new ArrayList<String>();
        Edition master = editions.get(masterId);
        if (master == null) {
            problems.add("master edition '" + masterId + "' is missing");
            return problems;
        }
        for (Edition e : editions.values()) {
            for (String c : e.capabilities) {
                if (!master.capabilities.contains(c)) {
                    problems.add(e.id + " has capability '" + c + "' that the master does not have");
                }
                if (!capabilityDocs.containsKey(c)) {
                    problems.add(e.id + " uses undocumented capability '" + c + "'");
                }
            }
        }
        Edition lite = editions.get("lite");
        Edition max = editions.get("max");
        if (lite != null && max != null) {
            for (String c : lite.capabilities) {
                if (!max.capabilities.contains(c)) problems.add("lite has '" + c + "' but max does not");
            }
        }
        return problems;
    }


    /** Whether this build carries an edition by that id. */
    public boolean known(String id) { return id != null && editions.containsKey(id); }

    /** The edition's own name, or the id itself when the build does not carry it. */
    public String nameOf(String id) {
        Edition e = editions.get(id);
        return e == null ? (id == null ? "" : id) : e.name;
    }

    public String masterId() { return masterId; }
    public Edition master() { return editions.get(masterId); }
    public Edition active() { return editions.get(activeId); }
    public String activeId() { return activeId; }
    public void setActive(String id) { if (editions.containsKey(id)) activeId = id; }
    public List<Edition> all() { return new ArrayList<Edition>(editions.values()); }
    public Edition byId(String id) { return editions.get(id); }
    public String capabilityDoc(String c) { return capabilityDocs.getOrDefault(c, ""); }
    public Set<String> allCapabilities() { return new LinkedHashSet<String>(capabilityDocs.keySet()); }

    public boolean has(String capability) { return active().has(capability); }

    /** Feature string for the interface: capability name plus whether this edition has it. */
    public String describe(String capability) {
        return capability + " (" + (has(capability) ? "included" : "not in this edition") + ")";
    }

    public static String textOf(String resource) {
        try (InputStream in = EditionRegistry.class.getResourceAsStream(resource)) {
            if (in == null) return "";
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static String version() {
        String v = textOf("/version.txt").trim();
        return v.isEmpty() ? Util.safeName("unknown") : v;
    }
}
