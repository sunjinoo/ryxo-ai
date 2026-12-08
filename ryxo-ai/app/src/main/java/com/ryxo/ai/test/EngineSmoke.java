package com.ryxo.ai.test;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.engine.ChatMessage;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeComponent;
import com.ryxo.ai.engine.RuntimeManager;
import com.ryxo.ai.engine.TokenListener;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Proves the engine path end to end on this machine: install the runtime, install a model, start llama-server,
 * ask a question and print the tokens as they arrive. Run with: ./smoke-engine.sh
 */
public final class EngineSmoke {

    public static void main(String[] args) throws Exception {
        Path home = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("ryxo-ai-smoke-");
        AppPaths.init(home);
        Log.init(AppPaths.logs());
        Settings settings = Settings.load(AppPaths.settingsFile());
        settings.set("models.contextTokens", 1024);
        settings.set("models.maxTokens", 96);
        System.out.println("data dir " + home);

        RuntimeCatalog runtimeCatalog = RuntimeCatalog.load();
        RuntimeManager runtimes = new RuntimeManager(runtimeCatalog, AppPaths.runtimes());
        String platform = RuntimeCatalog.platformId();
        RuntimeComponent llm = runtimeCatalog.forPlatform("llm", platform, false);
        System.out.println("runtime for " + platform + ": " + (llm == null ? "none recorded" : llm.id + " " + llm.version
                + " (" + Util.humanBytes(llm.bytes) + ")"));
        if (llm == null) {
            System.out.println("RESULT: no runtime recorded for this platform");
            return;
        }
        if (!runtimes.installed(llm)) {
            long t0 = System.currentTimeMillis();
            boolean ok = runtimes.installNow(llm, null);
            System.out.println("runtime install: " + (ok ? "ok in " + (System.currentTimeMillis() - t0) + " ms" : "FAILED"));
            if (!ok) {
                System.out.println("RESULT: runtime install failed");
                return;
            }
        }
        System.out.println("runtime binary: " + runtimes.findBinary(llm));

        ModelCatalog catalog = ModelCatalog.load();
        ModelSpec compact = catalog.byLevel("compact");
        ModelManager models = new ModelManager(catalog, AppPaths.models());
        if (!models.allFilesPresent(compact)) {
            long t0 = System.currentTimeMillis();
            boolean ok = models.installNow(compact, null);
            System.out.println("model install: " + (ok ? "ok in " + (System.currentTimeMillis() - t0) + " ms" : "FAILED"));
            if (!ok) {
                System.out.println("RESULT: model install failed");
                return;
            }
        }
        models.activate(compact);

        EngineManager engines = new EngineManager(models, runtimes, settings);
        System.out.println("engine state before start: " + engines.state() + " - " + engines.message());
        long t0 = System.currentTimeMillis();
        engines.prepare();
        System.out.println("engine ready in " + (System.currentTimeMillis() - t0) + " ms: " + engines.message());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> reply = new AtomicReference<String>("");
        AtomicReference<String> error = new AtomicReference<String>("");
        StringBuilder seen = new StringBuilder();
        long genStart = System.currentTimeMillis();
        engines.generate(List.of(
                        ChatMessage.system("You are Lisa, a local assistant. Answer in one short sentence."),
                        ChatMessage.user("Say hello and name the model family you belong to.")),
                new TokenListener() {
                    @Override public void onToken(String piece) {
                        seen.append(piece);
                        System.out.print(piece);
                        System.out.flush();
                    }
                    @Override public void onDone(String full) { reply.set(full); done.countDown(); }
                    @Override public void onError(String message) { error.set(message); done.countDown(); }
                });
        done.await(180, TimeUnit.SECONDS);
        long ms = System.currentTimeMillis() - genStart;
        System.out.println();
        if (!error.get().isEmpty()) {
            System.out.println("RESULT: generation failed - " + error.get());
            engines.unload();
            return;
        }
        String text = reply.get() == null ? "" : reply.get().trim();
        System.out.println("---");
        System.out.println("reply (" + text.length() + " chars in " + ms + " ms): " + text);
        System.out.println("RESULT: " + (text.isEmpty() ? "EMPTY REPLY" : "real reply received from the local model"));
        engines.unload();
    }
}
