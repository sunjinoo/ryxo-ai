package com.ryxo.ai.test;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.LlamaCppEngine;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeManager;
import com.ryxo.ai.models.GgufReader;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Proves the "a model is a plug" path: point at a GGUF that is not in models.json, read what it says about itself,
 * load it, and ask it something. Run: ImportTest <data dir> <file.gguf> [question]
 */
public final class ImportTest {

    public static void main(String[] args) throws Exception {
        Path home = Path.of(args[0]);
        Path file = Path.of(args[1]);
        String question = args.length > 2 ? args[2] : "Say hello in one short sentence.";
        AppPaths.init(home);
        Log.init(AppPaths.logs());
        Settings settings = Settings.load(AppPaths.settingsFile());
        settings.set("models.contextTokens", 2048);
        settings.set("models.maxTokens", 96);
        ModelCatalog catalog = ModelCatalog.load();
        ModelManager models = new ModelManager(catalog, AppPaths.models());
        RuntimeManager runtimes = new RuntimeManager(RuntimeCatalog.load(), AppPaths.runtimes());
        LlamaCppEngine.resolver = runtimes;
        LlamaCppEngine.models = models;
        EngineManager engines = new EngineManager(models, runtimes, settings);

        System.out.println("catalogue before import: " + catalog.size() + " models");
        ModelSpec spec;
        try {
            spec = models.importFile(file);
        } catch (Exception e) {
            System.out.println("RESULT: refused: " + e.getMessage());
            return;
        }
        GgufReader.Meta meta = models.metadata(spec);
        System.out.println("imported id:      " + spec.id);
        System.out.println("name from file:   " + spec.name + " (" + spec.quantization + ")");
        System.out.println("bytes:            " + spec.totalBytes);
        System.out.println("architecture:     " + (meta == null ? "unreadable" : meta.architecture()));
        System.out.println("layers / ctx:     " + (meta == null ? "?" : meta.blockCount() + " / " + meta.contextLength()));
        System.out.println("catalogue after:  " + catalog.size() + " models");
        System.out.println("file used in place: " + models.filePath(spec, spec.files.get(0)));
        System.out.println("state:            " + models.status(spec).state);

        models.activate(spec);
        engines.refresh();
        try {
            long t0 = System.currentTimeMillis();
            engines.prepare();
            System.out.println("engine ready in " + (System.currentTimeMillis() - t0) + " ms: " + engines.message());
        } catch (Exception e) {
            System.out.println("RESULT: the engine refused it: " + e.getMessage());
            return;
        }
        StringBuilder seen = new StringBuilder();
        CountDownLatch done = new CountDownLatch(1);
        engines.generate(List.of(ChatMessage.user(question)), new com.ryxo.ai.engine.TokenListener() {
            @Override public void onToken(String piece) { seen.append(piece); }
            @Override public void onDone(String full) { done.countDown(); }
            @Override public void onError(String message) { seen.append(" ERROR ").append(message); done.countDown(); }
        });
        done.await(120, TimeUnit.SECONDS);
        System.out.println("answer: " + seen.toString().replace('\n', ' ').trim());
        engines.unload();
        models.shutdown();
        System.out.println("RESULT: imported, loaded and answered");
    }
}
