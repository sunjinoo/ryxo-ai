package com.ryxo.ai.core;

import java.util.function.Consumer;

/**
 * What the rest of the application is allowed to ask of the voice.
 *
 * <p>The voice is the one capability Max and Lite leave out, so everything outside the voice package talks to it
 * through this interface and through {@code App.voice}, which is null in a build that does not carry it. Nothing here
 * names a class from the voice package, so a package without the voice still compiles, starts and runs.
 */
public interface Speech {

    boolean canSpeak();

    /** Why the speaker cannot be used, in words a person can act on; empty when it can. */
    String speechReason();

    boolean canListen();

    String listenStatus();

    void listenOnce(Consumer<String> onText, Consumer<String> onError);

    void speak(String text);

    /** Queues one sentence to be read aloud, behind anything already being said. */
    void say(String text);

    void stopSpeaking();

    boolean isSpeaking();

    int pendingCount();
}
