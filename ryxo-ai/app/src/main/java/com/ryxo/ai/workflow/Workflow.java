package com.ryxo.ai.workflow;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A reusable local sequence of tool steps. Steps are tool ids; the engine can only run tools it knows. */
public final class Workflow {
    public String id;
    public String name;
    public String description = "";
    public final List<String> steps = new ArrayList<String>();
    public boolean confirmEach;
    public boolean enabled = true;
    public String created = Util.nowIso();
    public final List<String> history = new ArrayList<String>();

    public Workflow(String id, String name) {
        this.id = id;
        this.name = name;
    }

    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("name", name);
        m.put("description", description);
        m.put("steps", new ArrayList<Object>(steps));
        m.put("confirmEach", confirmEach);
        m.put("enabled", enabled);
        m.put("created", created);
        m.put("history", new ArrayList<Object>(history));
        return m;
    }

    public static Workflow fromJson(Map<String, Object> m) {
        Workflow w = new Workflow(Json.str(m.get("id"), Util.shortId()), Json.str(m.get("name"), "Workflow"));
        w.description = Json.str(m.get("description"), "");
        for (Object o : Json.arr(m.get("steps"))) w.steps.add(String.valueOf(o));
        w.confirmEach = Json.bool(m.get("confirmEach"), false);
        w.enabled = Json.bool(m.get("enabled"), true);
        w.created = Json.str(m.get("created"), Util.nowIso());
        for (Object o : Json.arr(m.get("history"))) w.history.add(String.valueOf(o));
        return w;
    }
}
