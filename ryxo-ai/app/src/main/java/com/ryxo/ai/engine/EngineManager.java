package com.ryxo.ai.engine;

import com.ryxo.ai.core.EventBus;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;

import java.util.List;

/**
 * The single place the rest of the application asks for a reply. It knows whether a model is active, whether the
 * runtime exists, and it reports the honest reason when it cannot answer.
 */
public final class EngineManager {

    public enum State { NO_MODEL, MODEL_NOT_INSTALLED, NO_RUNTIME, IDLE, LOADING, READY, ERROR }

    private final ModelManager models;
    private final RuntimeManager runtimes;
    private final Settings settings;
    private final LlamaCppEngine engine;
    private volatile State state = State.NO_MODEL;
    private volatile String message = "";
    private volatile Thread loadThread;
    /** How many starts have been asked for, so a start that never reaches the log is still visible. */
    private final java.util.concurrent.atomic.AtomicInteger starts =
            new java.util.concurrent.atomic.AtomicInteger();
    /**
     * True from the moment a start is asked for until it finishes.
     *
     * Without this the status line read "is starting" whenever a model was chosen and nothing was running, which is a
     * sentence about a start that is not happening: the one press a new install depends on did not start anything.
     */
    private volatile boolean starting;

    public EngineManager(ModelManager models, RuntimeManager runtimes, Settings settings) {
        this.models = models;
        this.runtimes = runtimes;
        this.settings = settings;
        this.engine = new LlamaCppEngine(runtimes.dir());
        refresh();
    }

    public LlamaCppEngine engine() { return engine; }
    public State state() { return state; }
    public String message() { return message; }

    public boolean ready() { return state == State.READY || state == State.LOADING; }

    public int startAttempts() { return starts.get(); }

    public boolean startingNow() { return starting; }

    public GenParams params() {
        return new GenParams(
                settings.getInt("models.maxTokens", 512),
                settings.getDouble("models.temperature", 0.7),
                settings.getInt("models.contextTokens", 4096),
                settings.getInt("performance.threads", 0),
                settings.getInt("performance.gpuLayers", 0));
    }

    /** Recomputes what can be said about the engine without starting anything. */
    public synchronized void refresh() {
        ModelSpec active = models.activeSpec();
        if (active == null) {
            state = State.NO_MODEL;
            message = com.ryxo.ai.core.I18n.t("engine.noModel");
        } else if (!models.allFilesPresent(active)) {
            state = State.MODEL_NOT_INSTALLED;
            message = com.ryxo.ai.core.I18n.t("engine.filesMissing", "name", active.name);
        } else if (!engine.available()) {
            state = State.NO_RUNTIME;
            message = engine.reason();
        } else if (engine.loaded()) {
            state = State.READY;
            message = com.ryxo.ai.core.I18n.t("engine.ready", "name", active.name, "mechanism", engine.mechanism());
        } else {
            // A model with no engine is "ready to start", not "starting": only a start in flight may say that.
            state = starting ? State.LOADING : State.IDLE;
            message = com.ryxo.ai.core.I18n.t(starting ? "engine.starting" : "engine.loading", "name", active.name);
        }
        EventBus.publish(EventBus.VOICE_STATE, state);
    }

    /** Starts the model if it is not running. Blocking; the interface calls it on a worker thread. */
    public synchronized void prepare() throws Exception {
        starts.incrementAndGet();
        starting = true;
        ModelSpec asked = models.activeSpec();
        // The first line of every start, before anything is checked, decrypted or unpacked. A start that never reaches
        // the engine's own line is then a step that hung, and not a press that did nothing.
        Log.info("engine", "start requested for " + (asked == null ? "no model" : asked.id));
        try {
        refresh();
        ModelSpec active = models.activeSpec();
        if (active == null) throw new IllegalStateException(com.ryxo.ai.core.I18n.t("engine.noModel"));
        if (!engine.available()) throw new IllegalStateException(engine.reason());
        // Refuse a model that cannot fit, in words a person can act on. Without this a model larger than the machine
        // dies inside llama.cpp and the app shows a page of server log instead of "this needs 6 GB and you have 2".
        try {
            com.ryxo.ai.hw.HardwareProbe.Info hw = com.ryxo.ai.hw.HardwareProbe.probe(
                    com.ryxo.ai.core.AppPaths.models());
            com.ryxo.ai.models.ModelRequirements.Assessment need = com.ryxo.ai.models.ModelRequirements.assess(
                    active, params().contextTokens, hw, null);
            if (hw == null || hw.ramTotalMb <= 0) {
                Log.info("engine", "memory check skipped for " + active.id
                        + ": this platform does not report how much memory the machine has");
            }
            if (com.ryxo.ai.models.ModelRequirements.INSUFFICIENT.equals(need.verdict)) {
                // A refusal is a stop, and a stop that says nothing is what this whole fix is about.
                String why = "this model needs about " + need.minRamMb
                        + " MB of memory and this machine has " + hw.ramTotalMb + " MB, so it will not fit ("
                        + active.name + ", " + com.ryxo.ai.core.Util.humanBytes(active.totalBytes) + ")";
                Log.warn("engine", "not starting " + active.id + ": " + why);
                state = State.ERROR;
                message = why;
                EventBus.publish(EventBus.VOICE_STATE, state);
                throw new IllegalStateException(why);
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            com.ryxo.ai.core.Log.warn("engine", "cannot check memory for " + active.id + ": " + e.getMessage());
        }
        if (engine.loaded()) return;
        state = State.LOADING;
        message = com.ryxo.ai.core.I18n.t("engine.starting", "name", active.name);
        EventBus.publish(EventBus.VOICE_STATE, state);
        try {
            engine.load(active, params());
            state = State.READY;
            message = com.ryxo.ai.core.I18n.t("engine.ready", "name", active.name, "mechanism", engine.mechanism());
        } catch (Exception e) {
            state = State.ERROR;
            message = e.getMessage() == null ? e.toString() : e.getMessage();
            Log.error("engine", "cannot start the model", e);
            throw e;
        } finally {
            EventBus.publish(EventBus.VOICE_STATE, state);
        }
        } finally {
            starting = false;
        }
    }

    /**
     * The press that chooses a model also starts it.
     *
     * Recording the choice alone left the window saying "is starting" with nothing starting: nothing on that screen
     * asks the engine for anything, so the only starts were the app's own and the setup wizard's.
     */
    public void activateAndStart(ModelSpec spec, Runnable onReady, java.util.function.Consumer<String> onError) {
        models.activate(spec);
        prepareAsync(onReady, onError);
    }

    public void prepareAsync(Runnable onReady, java.util.function.Consumer<String> onError) {
        loadThread = new Thread(() -> {
            try {
                prepare();
                if (onReady != null) onReady.run();
            } catch (Exception e) {
                if (onError != null) onError.accept(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, "ryxo-engine-load");
        loadThread.setDaemon(true);
        loadThread.start();
    }

    public void generate(List<ChatMessage> messages, TokenListener listener) {
        if (!engine.loaded()) {
            listener.onError(message);
            return;
        }
        engine.generate(messages, params(), listener);
    }

    /**
     * One answer that should be as steady as the machine can make it: a low temperature and a short reply. Used where
     * the question has one right answer in the user's own files and a creative one would be a wrong one.
     */
    public void generate(List<ChatMessage> messages, double temperature, int maxTokens, TokenListener listener) {
        if (!engine.loaded()) {
            listener.onError(message);
            return;
        }
        GenParams base = params();
        engine.generate(messages, new GenParams(maxTokens, temperature, base.contextTokens, base.threads,
                base.gpuLayers), listener);
    }

    public void cancel() { engine.cancel(); }

    public void unload() {
        engine.unload();
        refresh();
    }

    public String describe() {
        return engine.mechanism() + " — " + runtimes.status("llm");
    }
}
