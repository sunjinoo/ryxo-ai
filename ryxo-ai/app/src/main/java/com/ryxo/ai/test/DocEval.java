package com.ryxo.ai.test;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.docs.DocumentService;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeComponent;
import com.ryxo.ai.engine.RuntimeManager;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The document question set, asked through the product's own code: the real runtime install, the real model install,
 * the real engine, DocumentService.ask() with the same maxChunks the window passes. No port, no re-implementation -
 * if this prints an answer, that answer came out of the shipped path.
 *
 * Run with: java ... com.ryxo.ai.test.DocEval <data dir> <questions.json> <document.txt>
 */
public final class DocEval {

    public static void main(String[] args) throws Exception {
        Path home = Path.of(args.length > 0 ? args[0] : "/tmp/ryxo-ai-doceval");
        Path questionsFile = Path.of(args.length > 1 ? args[1] : "/tmp/ai-eval/questions.json");
        Path docFile = Path.of(args.length > 2 ? args[2] : "/tmp/ai-eval/document-ar.txt");
        AppPaths.init(home);
        Log.init(AppPaths.logs());
        Settings settings = Settings.load(AppPaths.settingsFile());
        settings.set("models.contextTokens", 2048);
        settings.set("models.maxTokens", 160);
        System.out.println("data dir " + home);

        RuntimeCatalog runtimeCatalog = RuntimeCatalog.load();
        RuntimeManager runtimes = new RuntimeManager(runtimeCatalog, AppPaths.runtimes());
        // App.java:75 does this at start-up; without it the engine cannot see an encrypted runtime.
        com.ryxo.ai.engine.LlamaCppEngine.resolver = runtimes;
        String platform = RuntimeCatalog.platformId();
        RuntimeComponent llm = runtimeCatalog.forPlatform("llm", platform, false);
        if (llm == null) { System.out.println("RESULT: no runtime recorded for " + platform); return; }
        if (!runtimes.installed(llm)) {
            long t0 = System.currentTimeMillis();
            boolean ok = runtimes.installNow(llm, null);
            System.out.println("runtime install (" + llm.id + " " + llm.version + "): "
                    + (ok ? "ok in " + (System.currentTimeMillis() - t0) + " ms" : "FAILED"));
            if (!ok) { System.out.println("RESULT: runtime install failed"); return; }
        } else {
            System.out.println("runtime already installed: " + llm.id + " " + llm.version);
        }
        System.out.println("runtime binary: " + runtimes.findBinary(llm));

        ModelCatalog catalog = ModelCatalog.load();
        ModelSpec compact = catalog.byLevel("compact");
        ModelManager models = new ModelManager(catalog, AppPaths.models());
        com.ryxo.ai.engine.LlamaCppEngine.models = models;   // App.java:76 does this at start-up
        if (!models.allFilesPresent(compact)) {
            long t0 = System.currentTimeMillis();
            boolean ok = models.installNow(compact, null);
            System.out.println("model install (" + compact.id + "): "
                    + (ok ? "ok in " + (System.currentTimeMillis() - t0) + " ms" : "FAILED"));
            if (!ok) { System.out.println("RESULT: model install failed"); return; }
        } else {
            System.out.println("model already installed: " + compact.id);
        }
        System.out.println("model bytes on disk: " + Util.humanBytes(models.bytesOnDisk(compact)));
        models.activate(compact);

        EngineManager engines = new EngineManager(models, runtimes, settings);
        engines.refresh();
        long t0 = System.currentTimeMillis();
        engines.prepare();
        System.out.println("engine ready in " + (System.currentTimeMillis() - t0) + " ms: " + engines.message());

        DocumentService docs = new DocumentService(AppPaths.root().resolve("documents"));
        DocumentService.Document d = docs.importFile(docFile);
        System.out.println("document " + d.name + ": " + d.chars + " chars, " + d.chunks.size() + " chunks");

        Map<String, Object> qs = Json.parseObject(Files.readString(questionsFile, StandardCharsets.UTF_8));
        StringBuilder out = new StringBuilder();
        out.append("id\texpected\tanswer\n");
        for (Object o : Json.arr(qs.get("questions"))) {
            Map<String, Object> q = Json.obj(o);
            String id = Json.str(q.get("id"), "");
            String question = Json.str(q.get("q"), "");
            long q0 = System.currentTimeMillis();
            DocumentService.Answer ans = docs.answer(d.id, question, engines, 4);
            String answer = ans.text;
            long ms = System.currentTimeMillis() - q0;
            String flat = answer.replace('\n', ' ').trim();
            System.out.println(id + " | " + flat + "  [" + ans.label() + "]  (" + ms + " ms)");
            System.out.println("      from " + ans.passages.size() + " passage(s): "
                    + DocumentService.Answer.readable(ans.passages.isEmpty() ? "" : ans.passages.get(0)).substring(
                            0, Math.min(90, DocumentService.Answer.readable(
                                    ans.passages.isEmpty() ? "" : ans.passages.get(0)).length())));
            out.append(id).append('\t').append(Json.str(q.get("expected"), "")).append('\t').append(flat).append('\n');
        }
        Files.writeString(Path.of("doceval-answers.txt"), out.toString(), StandardCharsets.UTF_8);
        engines.unload();
        models.shutdown();
        System.out.println("RESULT: answers written to doceval-answers.txt");
    }
}
