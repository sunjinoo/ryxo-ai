package com.ryxo.ai.test;

import com.ryxo.ai.chat.ChatService;
import com.ryxo.ai.chat.Conversation;
import com.ryxo.ai.chat.ConversationStore;
import com.ryxo.ai.chat.ConversationSummarizer;
import com.ryxo.ai.chat.ContextBuilder;
import com.ryxo.ai.chat.Message;
import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeManager;
import com.ryxo.ai.memory.MemoryStore;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Chat end to end: a real turn, persistence, a memory command, and the end-of-conversation summary. */
public final class ChatSmoke {

    public static void main(String[] args) throws Exception {
        Path home = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("ryxo-ai-chat-");
        AppPaths.init(home);
        Log.init(AppPaths.logs());
        Settings settings = Settings.load(AppPaths.settingsFile());
        settings.set("models.contextTokens", 2048);
        settings.set("models.maxTokens", 120);

        ModelCatalog catalog = ModelCatalog.load();
        ModelManager models = new ModelManager(catalog, AppPaths.models());
        RuntimeManager runtimes = new RuntimeManager(RuntimeCatalog.load(), AppPaths.runtimes());
        EngineManager engines = new EngineManager(models, runtimes, settings);
        ConversationStore store = new ConversationStore(AppPaths.conversations());
        MemoryStore memory = new MemoryStore(AppPaths.memory());
        ChatService chat = new ChatService(store, memory, engines, models, settings);

        if (models.activeSpec() == null && catalog.byLevel("compact") != null) {
            models.activate(catalog.byLevel("compact"));
        }
        engines.refresh();
        System.out.println("engine: " + engines.state() + " - " + engines.message());
        if (engines.state() != EngineManager.State.READY) engines.prepare();

        Conversation c = store.create(models.activeSpec() == null ? "" : models.activeSpec().id);
        CountDownLatch done = new CountDownLatch(1);
        StringBuilder streamed = new StringBuilder();
        chat.send(c, "Remember that my name is Mohamed. Then say hello in one short sentence.", new ChatService.Stream() {
            @Override public void onToken(String piece) { streamed.append(piece); System.out.print(piece); System.out.flush(); }
            @Override public void onDone(Message m, ContextBuilder.Context ctx) {
                System.out.println();
                System.out.println("context: " + ctx.messages.size() + " messages, ~" + ctx.tokens + " tokens, "
                        + ctx.usedMemory.size() + " memories, " + ctx.usedSources.size() + " sources, summary used=" + ctx.usedSummary);
                done.countDown();
            }
            @Override public void onError(String message) { System.out.println("ERROR " + message); done.countDown(); }
        });
        done.await(180, TimeUnit.SECONDS);

        Conversation reloaded = store.load(c.id);
        System.out.println("persisted messages: " + (reloaded == null ? "none" : reloaded.messages.size()));
        System.out.println("memories stored: " + memory.all().size()
                + (memory.all().isEmpty() ? "" : " -> " + memory.all().get(0).text));

        Map<String, Object> summary = ConversationSummarizer.summarize(reloaded, engines, models.activeSpec() == null ? "" : models.activeSpec().name);
        reloaded.summary = summary;
        store.save(reloaded);
        System.out.println();
        System.out.println("--- conversation summary (byModel=" + summary.get("byModel") + ")");
        System.out.println(Json.str(summary.get("text"), ""));
        System.out.println("--- inside view");
        System.out.println(Json.pretty(summary.get("inside")));
        System.out.println("RESULT: " + (reloaded.messages.size() >= 2 ? "chat turn and summary completed" : "chat turn failed"));
        engines.unload();
    }
}
