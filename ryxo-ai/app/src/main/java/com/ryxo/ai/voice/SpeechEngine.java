package com.ryxo.ai.voice;

/**
 * A speech engine this machine really has. Each implementation drives an engine that is installed or downloaded and
 * verified; when none is available the engine says why and Lisa stays silent instead of pretending to speak.
 */
public interface SpeechEngine {
    boolean available();

    String mechanism();

    String reason();

    void speak(String text, VoiceProfile profile, String languageCode) throws Exception;

    void stop();

    boolean speaking();

    /**
     * The voice this engine can actually produce: "female" (Lisa) or "male" (Alex). The interface names the assistant
     * from this, so it never calls a male voice Lisa.
     */
    default String builtinPersona() { return "female"; }
}
