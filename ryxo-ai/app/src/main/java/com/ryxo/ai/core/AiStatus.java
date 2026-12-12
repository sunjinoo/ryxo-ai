package com.ryxo.ai.core;

import com.ryxo.ai.engine.EngineManager;
import com.ryxo.ai.models.ModelManager;
import com.ryxo.ai.models.ModelSpec;

/**
 * What the assistant can do on this machine right now, and what to do about it when it cannot.
 *
 * <p>The engine already knows its own state; this does not repeat that work. It turns the state into one sentence a
 * person can act on, in the interface language, naming the page that fixes it. Every state has a sentence: nothing
 * here says "coming soon" or stays silent, and a state that is not ready says why rather than only that.
 */
public final class AiStatus {

    public enum State { READY, NEEDS_MODEL, NEEDS_RUNTIME, IDLE, LOADING, FAILED }

    public static final class Status {
        public final State state;
        /** The sentence, as a language-table key and its values, so the answer speaks the user's language. */
        public final String key;
        public final Object[] values;
        public final String modelName;

        Status(State state, String key, String modelName, Object... values) {
            this.state = state;
            this.key = key;
            this.modelName = modelName == null ? "" : modelName;
            this.values = values;
        }

        public boolean ready() { return state == State.READY; }

        public String sentence() { return I18n.t(key, values); }
    }

    private AiStatus() { }

    /** Reads the running engine and the chosen model. Never throws: an absent engine is a state, not an error. */
    public static Status of(EngineManager engines, ModelManager models) {
        ModelSpec spec = models == null ? null : models.activeSpec();
        EngineManager.State state = engines == null ? null : engines.state();
        boolean files = spec != null && models.allFilesPresent(spec);
        String name = spec == null ? "" : spec.name;
        String message = engines == null ? "" : engines.message();
        return map(state, files, name, message);
    }

    /** The mapping on its own, so every state can be checked without a running engine. */
    public static Status map(EngineManager.State state, boolean filesPresent, String modelName, String message) {
        String name = modelName == null ? "" : modelName;
        if (name.isEmpty() || state == EngineManager.State.NO_MODEL) {
            return new Status(State.NEEDS_MODEL, "ai.noModel", name);
        }
        if (!filesPresent || state == EngineManager.State.MODEL_NOT_INSTALLED) {
            return new Status(State.NEEDS_MODEL, "ai.filesMissing", name, "name", name);
        }
        if (state == EngineManager.State.NO_RUNTIME) {
            return new Status(State.NEEDS_RUNTIME, "ai.noRuntime", name, "name", name);
        }
        if (state == EngineManager.State.READY) {
            return new Status(State.READY, "ai.ready", name, "name", name);
        }
        if (state == EngineManager.State.IDLE) {
            // The model is here and nothing is running: say that, so a person is not told a start is under way.
            return new Status(State.IDLE, "ai.idle", name, "name", name);
        }
        if (state == EngineManager.State.LOADING) {
            return new Status(State.LOADING, "ai.loading", name, "name", name);
        }
        if (state == EngineManager.State.ERROR) {
            return new Status(State.FAILED, "ai.failed", name, "name", name,
                    "message", message == null || message.isEmpty() ? I18n.t("ai.noReason") : message);
        }
        // No engine state at all: the application has not looked yet, which is still "not ready, here is why".
        return new Status(State.NEEDS_MODEL, "ai.notChecked", name);
    }
}
