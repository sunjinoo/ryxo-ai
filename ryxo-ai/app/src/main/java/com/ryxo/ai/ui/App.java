package com.ryxo.ai.ui;

import com.ryxo.ai.chat.ChatService;
import com.ryxo.ai.chat.ConversationStore;
import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.docs.DocumentService;
import com.ryxo.ai.editions.EditionRegistry;
import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeManager;
import com.ryxo.ai.image.ImageService;
import com.ryxo.ai.kb.KnowledgeBase;
import com.ryxo.ai.memory.MemoryStore;
import com.ryxo.ai.models.ModelCatalog;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.voice.VoiceService;

/** Everything the interface talks to, built once at start-up. */
public final class App {

    /** Kept in step with app/version.txt. */
    public static final String VERSION = "1.0.0";

    public static Settings settings;
    public static EditionRegistry editions;
    public static ModelCatalog models;
    public static ModelManager modelManager;
    public static RuntimeCatalog runtimes;
    public static RuntimeManager runtimeManager;
    public static EngineManager engines;
    public static ConversationStore conversations;
    public static MemoryStore memory;
    public static ChatService chat;
    public static ImageService images;
    public static VoiceService voice;
    public static DocumentService documents;
    public static KnowledgeBase knowledge;

    private App() { }

    public static void boot(String[] args) {
        AppPaths.init(args.length > 0 ? java.nio.file.Paths.get(args[0]) : null);
        settings = Settings.load(AppPaths.settingsFile());
        editions = EditionRegistry.load(settings.getString("edition.active", "infinity"));
        models = ModelCatalog.load();
        modelManager = new ModelManager(models, AppPaths.models());
        runtimes = RuntimeCatalog.load();
        runtimeManager = new RuntimeManager(runtimes, AppPaths.runtimes());
        engines = new EngineManager(modelManager, runtimeManager, settings);
        conversations = new ConversationStore(AppPaths.conversations());
        memory = new MemoryStore(AppPaths.memory());
        documents = new DocumentService(AppPaths.root().resolve("documents"));
        knowledge = new KnowledgeBase(AppPaths.knowledge(), documents);
        com.ryxo.ai.chat.ContextBuilder.topicPolicy = com.ryxo.ai.editions.TopicPolicy.forEdition(editions.active());
        final com.ryxo.ai.chat.ConversationIndex history = new com.ryxo.ai.chat.ConversationIndex(conversations);
        com.ryxo.ai.chat.ContextBuilder.historyLookup = q -> history.recall(q, 3);
        chat = new ChatService(conversations, memory, engines, modelManager, settings);
        images = new ImageService(runtimeManager, runtimes, AppPaths.models(), AppPaths.root().resolve("images"));
        voice = new VoiceService(settings, AppPaths.runtimes(), AppPaths.models());
        Log.info("ui", "started, edition " + editions.activeId() + ", root " + AppPaths.root());
    }
}
