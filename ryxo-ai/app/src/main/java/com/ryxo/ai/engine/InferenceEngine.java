package com.ryxo.ai.engine;

import com.ryxo.ai.models.ModelSpec;

import java.util.List;

/** One way of running a model locally. Everything above this interface only sees text in and text out. */
public interface InferenceEngine {
    String id();

    String name();

    /** True only when the runtime was found and can be started. */
    boolean available();

    /** Why it is not available, in plain words. Empty when it is. */
    String reason();

    /** What is actually doing the work, in plain words. */
    String mechanism();

    void load(ModelSpec spec, GenParams params) throws Exception;

    void unload();

    boolean loaded();

    /** Streams the reply through the listener; returns when generation ends or the listener errors. */
    void generate(List<ChatMessage> messages, GenParams params, TokenListener listener);

    void cancel();
}
