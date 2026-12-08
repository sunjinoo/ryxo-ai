package com.ryxo.ai.workflow;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.tools.ToolRegistry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Runs a workflow step by step. Each step is a tool from the registry, the text flows from one to the next, and any
 * destructive step asks first. The run is recorded, so the user can see what actually happened.
 */
public final class WorkflowEngine {

    public static final class StepResult {
        public final String tool;
        public final boolean ok;
        public final String output;
        public final String error;

        StepResult(String tool, boolean ok, String output, String error) {
            this.tool = tool;
            this.ok = ok;
            this.output = output;
            this.error = error;
        }
    }

    public static final class RunResult {
        public final boolean ok;
        public final List<StepResult> steps = new ArrayList<StepResult>();
        public final String error;

        RunResult(boolean ok, String error) {
            this.ok = ok;
            this.error = error;
        }
    }

    private final Path dir;
    private final ToolRegistry tools;
    private final List<Workflow> workflows = new ArrayList<Workflow>();

    public WorkflowEngine(Path dir, ToolRegistry tools) {
        this.dir = dir;
        this.tools = tools;
        try { Files.createDirectories(dir); } catch (IOException e) { Log.error("workflow", "cannot create workflows dir", e); }
        load();
    }

    private void load() {
        try (var stream = Files.list(dir)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (!p.getFileName().toString().endsWith(".json")) continue;
                try {
                    workflows.add(Workflow.fromJson(Json.parseObject(Util.readText(p))));
                } catch (Exception e) {
                    Log.warn("workflow", "skipping unreadable workflow " + p.getFileName());
                }
            }
        } catch (IOException e) {
            Log.warn("workflow", "cannot list workflows: " + e.getMessage());
        }
    }

    public List<Workflow> all() { return new ArrayList<Workflow>(workflows); }

    public Workflow byId(String id) {
        for (Workflow w : workflows) if (w.id.equals(id)) return w;
        return null;
    }

    public Workflow create(String name, List<String> steps, boolean confirmEach) {
        Workflow w = new Workflow(Util.shortId(), name);
        w.steps.addAll(steps);
        w.confirmEach = confirmEach;
        workflows.add(w);
        save(w);
        return w;
    }

    public void save(Workflow w) {
        try {
            Util.writeText(dir.resolve(w.id + ".json"), Json.pretty(w.toJson()));
        } catch (IOException e) {
            Log.error("workflow", "cannot save workflow " + w.name, e);
        }
    }

    public void delete(String id) {
        workflows.removeIf(w -> w.id.equals(id));
        try {
            Files.deleteIfExists(dir.resolve(id + ".json"));
        } catch (IOException e) {
            Log.warn("workflow", "cannot delete workflow file: " + e.getMessage());
        }
    }

    public RunResult run(Workflow w, String input, ToolRegistry.Confirm confirm, Consumer<String> log) {
        RunResult result = new RunResult(true, null);
        if (!w.enabled) {
            return new RunResult(false, "this workflow is disabled");
        }
        String text = input == null ? "" : input;
        for (String toolId : w.steps) {
            ToolRegistry.Tool tool = tools.byId(toolId);
            if (tool == null) {
                result.steps.add(new StepResult(toolId, false, "", "unknown tool"));
                WorkflowEngine.history(result, w, toolId, false, "unknown tool");
                return new RunResult(false, "unknown tool: " + toolId);
            }
            if (log != null) log.accept("running " + tool.name + "…");
            ToolRegistry.Result r = tools.run(toolId, text, w.confirmEach || tool.destructive ? confirm : confirm);
            if (r.needsConfirmation) {
                result.steps.add(new StepResult(toolId, false, "", "needed confirmation"));
                WorkflowEngine.history(result, w, toolId, false, "needed confirmation");
                return new RunResult(false, "stopped at " + tool.name + ": it needs confirmation");
            }
            result.steps.add(new StepResult(toolId, r.ok, r.output, r.error));
            WorkflowEngine.history(result, w, toolId, r.ok, r.ok ? "" : r.error);
            if (!r.ok) return new RunResult(false, tool.name + ": " + r.error);
            text = r.output;
        }
        save(w);
        return result;
    }

    static void history(RunResult r, Workflow w, String tool, boolean ok, String note) {
        w.history.add(Util.nowIso() + " " + tool + (ok ? " ok" : " failed") + (note.isEmpty() ? "" : ": " + note));
        while (w.history.size() > 50) w.history.remove(0);
    }

    public Map<String, Object> summary(RunResult r) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("ok", r.ok);
        if (r.error != null) m.put("error", r.error);
        List<Object> steps = new ArrayList<Object>();
        for (StepResult s : r.steps) {
            steps.add(Json.map("tool", s.tool, "ok", s.ok, "output", s.output, "error", s.error));
        }
        m.put("steps", steps);
        return m;
    }
}
