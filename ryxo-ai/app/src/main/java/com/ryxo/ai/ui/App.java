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
    /** The listener RYXO Desktop dials, or null when this edition does not carry one. */
    public static com.ryxo.ai.link.BridgeServer bridge;

    public static Settings settings;
    public static EditionRegistry editions;
    /** What this build is: the one answer the window asks for its product and edition. */
    public static com.ryxo.ai.core.ProductIdentity identity;
    public static ModelCatalog models;
    public static ModelManager modelManager;
    public static RuntimeCatalog runtimes;
    public static RuntimeManager runtimeManager;
    public static EngineManager engines;
    public static ConversationStore conversations;
    public static MemoryStore memory;
    /** What the assistant answers to, and in which language: data, not code. */
    public static com.ryxo.ai.chat.Personas personas;
    public static ChatService chat;
    public static ImageService images;
    public static com.ryxo.ai.core.Speech voice;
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

    /** When the current stage began, so each line carries how long the stage before it took. */
    private static long bootStart = System.currentTimeMillis();

    private static void stage(String name) {
        long now = System.currentTimeMillis();
        Log.info("startup", "stage: " + name + "  (+" + (now - bootStart) + " ms since start)");
        bootStart = now;
    }


    public static void boot(String[] args) {
        bootStart = System.currentTimeMillis();
        AppPaths.init(args.length > 0 ? java.nio.file.Paths.get(args[0]) : null);
        // The log goes to a file as well as to the ring the interface shows. Without this the application's own
        // record of what it did - which voice spoke, which runtime it started - existed only until the window closed.
        Log.init(AppPaths.logs());
        // Every stage of the start-up is written down before it runs. A window that never appears leaves this file
        // behind, and its last line says which stage the application reached, so a start that fails on a machine
        // nobody can look at is diagnosed from the file instead of guessed at.
        stage("settings");
        settings = Settings.load(AppPaths.settingsFile());
        // A package knows what it is: the stamp beside the jar decides the edition, so an Infinity package started
        // against a data folder an older Lite run left behind still runs, and says, Infinity.
        editions = EditionRegistry.load(com.ryxo.ai.core.PackagedEdition.choose(
                com.ryxo.ai.core.PackagedEdition.read(),
                settings.getString("edition.active", "infinity")));
        identity = com.ryxo.ai.core.ProductIdentity.read(AppPaths.root(), editions);
        // A signed record describes the build, so when one is there it decides the edition the whole application runs
        // as, not just the words in the corner of the window.
        if (identity.source == com.ryxo.ai.core.ProductIdentity.Source.RECORD
                && !identity.editionId.equals(editions.activeId())) {
            editions = EditionRegistry.load(identity.editionId);
        }
        stage("models");
        models = ModelCatalog.load();
        modelManager = new ModelManager(models, AppPaths.models());
        stage("runtimes");
        runtimes = RuntimeCatalog.load();
        runtimeManager = new RuntimeManager(runtimes, AppPaths.runtimes());
        LlamaCppEngine.resolver = runtimeManager;
        LlamaCppEngine.models = modelManager;
        modelManager.autoSelectIfNone("lite".equals(editions.activeId()) ? "compact" : "large");
        engines = new EngineManager(modelManager, runtimeManager, settings);
        conversations = new ConversationStore(AppPaths.conversations());
        memory = new MemoryStore(AppPaths.memory());
        personas = new com.ryxo.ai.chat.Personas(AppPaths.root().resolve("wake-words.json"));
        personas.ensureDefaults();
        documents = new DocumentService(AppPaths.root().resolve("documents"));
        knowledge = new KnowledgeBase(AppPaths.knowledge(), documents);
        com.ryxo.ai.chat.ContextBuilder.topicPolicy = com.ryxo.ai.editions.TopicPolicy.forEdition(editions.active());
        final com.ryxo.ai.chat.ConversationIndex history = new com.ryxo.ai.chat.ConversationIndex(conversations);
        com.ryxo.ai.chat.ContextBuilder.historyLookup = (q, except) -> history.recall(q, 3, except);
        // Off in this release: what it injected was the question back, not the answer, and a small model continued
        // the transcript instead of answering. The key exists so it can be switched on without a build; there is
        // deliberately no control for it on any screen.
        com.ryxo.ai.chat.ContextBuilder.historyInjection = settings.getBool("chat.historyInjection", false);
        chat = new ChatService(conversations, memory, engines, modelManager, settings);
        tools = new com.ryxo.ai.tools.ToolRegistry(documents, engines);
        workflows = new com.ryxo.ai.workflow.WorkflowEngine(AppPaths.workflows(), tools);
        extensions = new com.ryxo.ai.ext.ExtensionManager(AppPaths.extensions());
        extensions.scan();
        permissions = new com.ryxo.ai.assistant.PermissionStore(AppPaths.root().resolve("permissions"));
        audit = new com.ryxo.ai.assistant.AuditLog(AppPaths.root().resolve("audit"));
        images = new ImageService(runtimeManager, runtimes, AppPaths.models(), AppPaths.root().resolve("images"));
        voice = (com.ryxo.ai.core.Speech) com.ryxo.ai.core.Ports.create("com.ryxo.ai.voice.VoiceService",
                settings, AppPaths.runtimes(), AppPaths.models());
        // The voice is given the sentence as it is said, not as it is typed. The rewrite is asked of the local
        // model once per distinct sentence, kept on disk, and it never holds up a playback.
        com.ryxo.ai.chat.Persona.useVoiceProfile(settings.getString("voice.profile",
                com.ryxo.ai.voice.VoiceProfile.defaultId()));
        // Who the assistant is: the user's choice when they made one, otherwise the voice the engine actually has.
        // Asked by name so the editions without the voice still build: they carry no VoiceService at all.
        Object spokenPersona = com.ryxo.ai.core.Ports.call(voice, "speechPersona");
        String engineVoice = spokenPersona instanceof String
                ? (String) spokenPersona : com.ryxo.ai.chat.Persona.FEMALE;
        com.ryxo.ai.chat.Persona.set(settings.getString("voice.persona", engineVoice));
        // Speech goes to the device the user chose, or to the system default when they have not chosen one.
        com.ryxo.ai.voice.tts.AudioOut.useDevice(settings.getString("voice.device", ""));
        spoken = new com.ryxo.ai.voice.SpokenText(AppPaths.root().resolve("voice/spoken-text.tsv"));
        // Only the large engine rewrites. Measured on the small one, the rewrite mangled a sentence that was merely
        // misspelled ("ya mohamed" came back as a different word), and a bad rewrite is worse than the original.
        if (!"lite".equals(editions.activeId())) spoken.setRewriter(new com.ryxo.ai.voice.SpokenRewriter(engines));
        else Log.info("voice", "spoken-text rewrite is off on this edition: the small engine does not rewrite well");
        // The Egyptian voice is told which spoken text to use, when this build carries it.
        com.ryxo.ai.core.Ports.callStatic("com.ryxo.ai.voice.tts.NamaaSpeechEngine", "useSpokenText", spoken);
        // Every launch leaves our link file where the other app looks, before any button is pressed. Without it the
        // other app would say RYXO AI is not installed on a machine where it is, which is a false statement about
        // the user's machine, and the only cure would be asking the user to press a button to fix our own record.
        try {
            com.ryxo.ai.link.DesktopLink.writeOwnForEdition(AppPaths.root(), VERSION, editions.activeId());
        } catch (Exception e) {
            Log.warn("link", "could not write our own descriptor: " + e.getMessage());
        }
        // Desktop's gate reads the shared membership directory, not our own folder, so the entry goes there. A Lite
        // build carries no code and writes nothing: an entry it cannot open would read as a member that cannot answer.
        if (!"lite".equals(editions.activeId())) {
            try {
                com.ryxo.ai.link.EcosystemLink.Pair pair =
                        com.ryxo.ai.link.EcosystemLink.sync(editions.activeId(), VERSION);
                if (pair.linked) Log.info("link", "membership entry written; pair with " + pair.peer);
                else Log.info("link", "membership entry written; " + pair.problem);
            } catch (Exception e) {
                Log.warn("link", "could not write the membership entry: " + e.getMessage());
            }
            try {
                bridge = new com.ryxo.ai.link.BridgeServer(com.ryxo.ai.link.BridgeServer.PORT,
                        editions.activeId(), VERSION, commitOrEmpty(), App::answerForDesktop,
                        () -> engines != null && engines.ready());
                bridge.start();
            } catch (Exception e) {
                Log.warn("link", "could not start the desktop bridge: " + e.getMessage());
            }
        }
        stage("ui ready");
        Log.info("ui", "started, edition " + editions.activeId() + ", root " + AppPaths.root());
    }

    /** One question from RYXO Desktop, answered by the model this app has loaded. */
    static com.ryxo.ai.link.BridgeServer.Result answerForDesktop(String question) {
        if (engines == null || modelManager == null) {
            return com.ryxo.ai.link.BridgeServer.Result.no("this app has not finished starting");
        }
        try {
            if (!engines.ready() || engines.state() == com.ryxo.ai.engine.EngineManager.State.IDLE) engines.prepare();
        } catch (Exception e) {
            String why = e.getMessage() == null ? e.toString() : e.getMessage();
            Log.warn("link", "cannot answer RYXO Desktop: " + why);
            return com.ryxo.ai.link.BridgeServer.Result.no(why);
        }
        com.ryxo.ai.models.ModelSpec active = modelManager.activeSpec();
        String model = active == null ? "" : active.name;
        StringBuilder answer = new StringBuilder();
        java.util.List<com.ryxo.ai.engine.ChatMessage> messages = new java.util.ArrayList<com.ryxo.ai.engine.ChatMessage>();
        messages.add(new com.ryxo.ai.engine.ChatMessage("system", com.ryxo.ai.chat.ContextBuilder.PERSONA));
        messages.add(new com.ryxo.ai.engine.ChatMessage("user", question));
        final String[] failure = {""};
        engines.generate(messages, new com.ryxo.ai.engine.TokenListener() {
            @Override public void onToken(String piece) { answer.append(piece); }
            @Override public void onDone(String full) { }
            @Override public void onError(String message) { failure[0] = message; }
        });
        if (!failure[0].isEmpty()) return com.ryxo.ai.link.BridgeServer.Result.no(failure[0]);
        String text = answer.toString().trim();
        if (text.isEmpty()) return com.ryxo.ai.link.BridgeServer.Result.no("the model returned nothing");
        return com.ryxo.ai.link.BridgeServer.Result.ok(text, model);
    }

    /** The commit this build came from, when the package records one. */
    static String commitOrEmpty() {
        try {
            return com.ryxo.ai.core.PackagedEdition.releaseForThisBuild();
        } catch (Exception e) {
            return "";
        }
    }
}
