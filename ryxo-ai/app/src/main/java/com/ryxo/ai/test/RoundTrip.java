package com.ryxo.ai.test;

import com.ryxo.ai.chat.ChatService;
import com.ryxo.ai.chat.ContextBuilder;
import com.ryxo.ai.chat.Conversation;
import com.ryxo.ai.chat.ConversationStore;
import com.ryxo.ai.chat.Message;
import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.LlamaCppEngine;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeManager;
import com.ryxo.ai.memory.MemoryStore;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One real message through the whole application: the same managers the window uses, a real engine, a real reply.
 * Prints the reply, the time to the first token and the total time, so the claim "it answers" is measured.
 */
public final class RoundTrip {

    public static void main(String[] args) throws Exception {
        Path home = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("ryxo-ai-roundtrip-");
        String prompt = args.length > 1 ? args[1] : "اسلم على محمد في جملة واحدة قصيرة.";
        AppPaths.init(home);
        Log.init(AppPaths.logs());
        Settings settings = Settings.load(AppPaths.settingsFile());
        if (settings.getInt("models.contextTokens", 0) <= 0) settings.set("models.contextTokens", 2048);
        settings.set("models.maxTokens", 160);

        ModelCatalog catalog = ModelCatalog.load();
        ModelManager models = new ModelManager(catalog, AppPaths.models());
        RuntimeManager runtimes = new RuntimeManager(RuntimeCatalog.load(), AppPaths.runtimes());
        LlamaCppEngine.resolver = runtimes;
        LlamaCppEngine.models = models;
        models.autoSelectIfNone("compact");
        EngineManager engines = new EngineManager(models, runtimes, settings);
        ConversationStore store = new ConversationStore(AppPaths.conversations());
        MemoryStore memory = new MemoryStore(AppPaths.memory());
        ChatService chat = new ChatService(store, memory, engines, models, settings);
        ContextBuilder.topicPolicy = com.ryxo.ai.editions.TopicPolicy.forEdition(
                com.ryxo.ai.editions.EditionRegistry.load(settings.getString("edition.active", "lite")).active());

        ModelSpec active = models.activeSpec();
        System.out.println("data dir: " + home);
        System.out.println("engine model: " + (active == null ? "none" : active.name + " " + active.quantization));
        long t0 = System.currentTimeMillis();
        engines.prepare();
        long startMs = System.currentTimeMillis() - t0;
        System.out.println("engine start: " + startMs + " ms - " + engines.message());
        if (engines.state() != EngineManager.State.READY) {
            System.out.println("NOT READY: " + engines.state() + " - " + engines.message());
            System.exit(2);
        }

        Conversation c = store.create(active == null ? "" : active.id);
        CountDownLatch done = new CountDownLatch(1);
        StringBuilder reply = new StringBuilder();
        AtomicLong firstToken = new AtomicLong(-1);
        AtomicLong tokens = new AtomicLong();
        long sendAt = System.currentTimeMillis();
        System.out.println("user: " + prompt);
        chat.send(c, prompt, new ChatService.Stream() {
            @Override public void onToken(String piece) {
                if (firstToken.get() < 0) firstToken.set(System.currentTimeMillis() - sendAt);
                tokens.incrementAndGet();
                reply.append(piece);
            }
            @Override public void onDone(Message m, ContextBuilder.Context ctx) {
                System.out.println("assistant: " + reply.toString().trim());
                System.out.println("first token: " + firstToken.get() + " ms");
                System.out.println("total: " + (System.currentTimeMillis() - sendAt) + " ms for " + tokens.get() + " pieces");
                System.out.println("context: " + ctx.messages.size() + " messages, ~" + ctx.tokens + " tokens");
                done.countDown();
            }
            @Override public void onError(String message) {
                System.out.println("ERROR: " + message);
                done.countDown();
            }
        });
        if (!done.await(180, TimeUnit.SECONDS)) System.out.println("TIMED OUT after 180 s");
        engines.unload();
    }
}
