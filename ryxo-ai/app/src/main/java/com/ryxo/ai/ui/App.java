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
import com.ryxo.ai.engine.LlamaCppEngine;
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
    /** The spoken-text layer: what the voice is given, as opposed to what the application wrote. */
    public static com.ryxo.ai.voice.SpokenText spoken;
    public static DocumentService documents;
    public static KnowledgeBase knowledge;
    public static com.ryxo.ai.tools.ToolRegistry tools;
    public static com.ryxo.ai.workflow.WorkflowEngine workflows;
    public static com.ryxo.ai.ext.ExtensionManager extensions;
    public static com.ryxo.ai.assistant.PermissionStore permissions;
    public static com.ryxo.ai.assistant.AuditLog audit;

    private App() { }

    /**
     * Keeps ryxo-ai.json honest: written while an engine is installed and active, removed when it is not, so RYXO
     * Desktop never follows a link to files that are gone.
     */
    public static void writeLinkFile() {
        try {
            com.ryxo.ai.models.ModelSpec spec = modelManager.activeSpec();
            if (spec == null || !modelManager.allFilesPresent(spec)) {
                com.ryxo.ai.bridge.AiLinkFile.invalidate(AppPaths.root());
                return;
            }
            java.util.List<java.nio.file.Path> files = new java.util.ArrayList<java.nio.file.Path>();
            for (com.ryxo.ai.models.ModelFile f : spec.files) files.add(modelManager.filePath(spec, f));
            com.ryxo.ai.engine.RuntimeComponent rt = runtimes.forPlatform("llm", com.ryxo.ai.engine.RuntimeCatalog.platformId(), false);
            java.nio.file.Path server = rt == null ? null : runtimeManager.findBinary(rt);
            com.ryxo.ai.bridge.AiLinkFile.write(AppPaths.root(), spec, files, server);
        } catch (Exception e) {
            Log.warn("bridge", "link file could not be updated: " + e.getMessage());
        }
    }

    public static void boot(String[] args) {
        AppPaths.init(args.length > 0 ? java.nio.file.Paths.get(args[0]) : null);
        settings = Settings.load(AppPaths.settingsFile());
        editions = EditionRegistry.load(settings.getString("edition.active", "infinity"));
        models = ModelCatalog.load();
        modelManager = new ModelManager(models, AppPaths.models());
        runtimes = RuntimeCatalog.load();
        runtimeManager = new RuntimeManager(runtimes, AppPaths.runtimes());
        LlamaCppEngine.resolver = runtimeManager;
        LlamaCppEngine.models = modelManager;
        modelManager.autoSelectIfNone("lite".equals(editions.activeId()) ? "compact" : "large");
        engines = new EngineManager(modelManager, runtimeManager, settings);
        conversations = new ConversationStore(AppPaths.conversations());
        memory = new MemoryStore(AppPaths.memory());
        documents = new DocumentService(AppPaths.root().resolve("documents"));
        knowledge = new KnowledgeBase(AppPaths.knowledge(), documents);
        com.ryxo.ai.chat.ContextBuilder.topicPolicy = com.ryxo.ai.editions.TopicPolicy.forEdition(editions.active());
        final com.ryxo.ai.chat.ConversationIndex history = new com.ryxo.ai.chat.ConversationIndex(conversations);
        com.ryxo.ai.chat.ContextBuilder.historyLookup = q -> history.recall(q, 3);
        chat = new ChatService(conversations, memory, engines, modelManager, settings);
        modelManager.addListener(status -> writeLinkFile());
        tools = new com.ryxo.ai.tools.ToolRegistry(documents, engines);
        workflows = new com.ryxo.ai.workflow.WorkflowEngine(AppPaths.workflows(), tools);
        extensions = new com.ryxo.ai.ext.ExtensionManager(AppPaths.extensions());
        extensions.scan();
        permissions = new com.ryxo.ai.assistant.PermissionStore(AppPaths.root().resolve("permissions"));
        audit = new com.ryxo.ai.assistant.AuditLog(AppPaths.root().resolve("audit"));
        images = new ImageService(runtimeManager, runtimes, AppPaths.models(), AppPaths.root().resolve("images"));
        voice = new VoiceService(settings, AppPaths.runtimes(), AppPaths.models());
        // The voice is given the sentence as it is said, not as it is typed. The rewrite is asked of the local
        // model once per distinct sentence, kept on disk, and it never holds up a playback.
        com.ryxo.ai.chat.Persona.useVoiceProfile(settings.getString("voice.profile",
                com.ryxo.ai.voice.VoiceProfile.defaultId()));
        spoken = new com.ryxo.ai.voice.SpokenText(AppPaths.root().resolve("voice/spoken-text.tsv"));
        // Only the large engine rewrites. Measured on the small one, the rewrite mangled a sentence that was merely
        // misspelled ("ya mohamed" came back as a different word), and a bad rewrite is worse than the original.
        if (!"lite".equals(editions.activeId())) spoken.setRewriter(new com.ryxo.ai.voice.SpokenRewriter(engines));
        else Log.info("voice", "spoken-text rewrite is off on this edition: the small engine does not rewrite well");
        com.ryxo.ai.voice.tts.NamaaSpeechEngine.useSpokenText(spoken);
        writeLinkFile();
        Log.info("ui", "started, edition " + editions.activeId() + ", root " + AppPaths.root());
    }
}
