package com.ryxo.ai.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Very small synchronous publish/subscribe used to keep pages in step with services. */
public final class EventBus {
    public static final String MODEL_STATE = "model.state";
    public static final String NOTIFICATION = "notification";
    public static final String VOICE_STATE = "voice.state";
    public static final String CONVERSATION = "conversation";
    public static final String MEMORY = "memory";
    public static final String KB = "kb";
    public static final String LINK = "link";
    public static final String ASSISTANT_ACTION = "assistant.action";
    public static final String SETTINGS = "settings";

    private static final Map<String, List<Consumer<Object>>> subs = new LinkedHashMap<String, List<Consumer<Object>>>();

    private EventBus() {}

    public static synchronized void on(String topic, Consumer<Object> c) {
        subs.computeIfAbsent(topic, k -> new ArrayList<Consumer<Object>>()).add(c);
    }

    public static void publish(String topic, Object payload) {
        List<Consumer<Object>> list;
        synchronized (EventBus.class) {
            List<Consumer<Object>> l = subs.get(topic);
            if (l == null) return;
            list = new ArrayList<Consumer<Object>>(l);
        }
        for (Consumer<Object> c : list) {
            try { c.accept(payload); }
            catch (RuntimeException e) { Log.warn("events", "subscriber failed on " + topic + ": " + e); }
        }
    }
}
