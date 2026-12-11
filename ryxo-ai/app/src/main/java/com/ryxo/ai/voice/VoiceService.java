package com.ryxo.ai.voice;

import com.ryxo.ai.core.EventBus;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Settings;
import com.ryxo.ai.voice.tts.NamaaModelManager;
import com.ryxo.ai.voice.tts.TtsEngines;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Lisa's ears and mouth: listen, transcribe, hand the text to whoever asked, and speak the answer. The state is
 * published so the interface can always show whether the microphone is open, and the microphone is never opened
 * without the user starting a listen.
 */
public final class VoiceService implements com.ryxo.ai.core.Speech {

    public enum State { IDLE, LISTENING, PROCESSING, SPEAKING, PAUSED, MIC_UNAVAILABLE, ENGINE_UNAVAILABLE }

    private final Settings settings;
    private final Microphone microphone = new Microphone();
    private final RecognitionEngine recognition;
    private final SpeechEngine speech;
    private final NamaaModelManager speechModels;
    private final com.ryxo.ai.voice.piper.PiperEngine voices;
    private final SpeechQueue queue;
    private volatile State state = State.IDLE;
    private volatile Thread wakeThread;
    private volatile boolean wakeRunning;

    public VoiceService(Settings settings, Path runtimesDir, Path modelsDir) {
        this.settings = settings;
        this.recognition = RecognitionEngine.detect(runtimesDir, modelsDir);
        this.speechModels = new NamaaModelManager(com.ryxo.ai.voice.tts.TtsModelManifest.namaa(), modelsDir);
        this.voices = TtsEngines.piper(runtimesDir, modelsDir);
        this.speech = TtsEngines.detect(runtimesDir, modelsDir);
        this.queue = new SpeechQueue(this::speakBlocking, this::stopSpeaking);
        try {
            this.queue.setSentenceGap(Integer.parseInt(settings.getString("voice.sentenceGap", "180").trim()));
        } catch (RuntimeException ignored) {
        }
    }

    public State state() { return state; }

    public RecognitionEngine recognition() { return recognition; }

    public SpeechEngine speech() { return speech; }

    /** Which voice the installed engine really has, so the interface names the assistant honestly. */
    public String speechPersona() { return speech.builtinPersona(); }

    public NamaaModelManager speechModels() { return speechModels; }

    /** The eight voices, their downloads and the engine that speaks with them. */
    public com.ryxo.ai.voice.piper.PiperEngine voices() { return voices; }

    /** True when the engine that is actually speaking is the downloaded-voice one. */
    public boolean speakingWithVoices() { return speech instanceof com.ryxo.ai.voice.piper.PiperEngine; }

    /** Everything the application says out loud goes through one queue, so two answers cannot talk over each other. */
    public SpeechQueue speechQueue() { return queue; }

    /** Queues one sentence behind whatever is being said. The interface never reaches the queue itself. */
    public void say(String text) { queue.say(text); }

    public boolean isSpeaking() { return queue.isSpeaking(); }

    /** Holds the queue: the sentence being spoken finishes and nothing new starts. */
    public void pauseSpeaking() { queue.pause(); }

    public void resumeSpeaking() { queue.resume(); }

    public boolean speechPaused() { return queue.isPaused(); }

    /** Ends the current sentence and moves to the next. */
    public void skipSentence() { queue.skip(); }

    public void setSentenceGap(int millis) { queue.setSentenceGap(millis); }

    public int sentenceGap() { return queue.sentenceGap(); }

    public int pendingCount() { return queue.pendingCount(); }

    public boolean canSpeak() { return speech.available(); }

    /** Why the speaker cannot be used, in words a person can act on; empty when it can. */
    public String speechReason() { return speech.available() ? "" : speech.reason(); }

    /** Speaks one utterance and waits for it. Called by the queue, never by the interface. */
    public void speakBlocking(String text) throws Exception {
        setState(State.SPEAKING);
        try {
            speech.speak(text, com.ryxo.ai.voice.VoiceProfile.byId(settings.getString("voice.profile",
                    com.ryxo.ai.voice.VoiceProfile.defaultId())), settings.getString("language.tts", "ar"));
        } finally {
            setState(State.IDLE);
        }
    }

    public boolean canListen() { return recognition.available() && Microphone.devices().size() > 0; }

    public String listenStatus() {
        if (Microphone.devices().isEmpty()) return "No microphone was found.";
        if (!recognition.available()) return recognition.reason();
        return "Ready to listen through " + recognition.mechanism() + ".";
    }

    private void setState(State s) {
        state = s;
        EventBus.publish(EventBus.VOICE_STATE, s);
    }

    /** One utterance: record, transcribe, hand the text on. Blocking; call it from a worker thread. */
    public void listenOnce(Consumer<String> onText, Consumer<String> onError) {
        if (!canListen()) {
            setState(Microphone.devices().isEmpty() ? State.MIC_UNAVAILABLE : State.ENGINE_UNAVAILABLE);
            onError.accept(listenStatus());
            return;
        }
        Path wav = null;
        try {
            setState(State.LISTENING);
            wav = Files.createTempFile("ryxo-listen-", ".wav");
            Path recorded = microphone.record(wav, 30, settings.getString("voice.inputDevice", ""));
            if (recorded == null) {
                setState(State.IDLE);
                onError.accept("I did not hear anything.");
                return;
            }
            setState(State.PROCESSING);
            String text = recognition.transcribe(recorded, settings.getString("language.stt", "ar"));
            setState(State.IDLE);
            if (text == null || text.trim().isEmpty()) {
                onError.accept("I could not make out any words.");
                return;
            }
            onText.accept(text.trim());
        } catch (Exception e) {
            setState(State.IDLE);
            Log.warn("voice", "listen failed: " + e.getMessage());
            onError.accept(e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            if (wav != null) {
                try { Files.deleteIfExists(wav); } catch (IOException ignored) { }
            }
        }
    }

    public void speak(String text) {
        if (!speech.available()) {
            Log.info("voice", "speech unavailable: " + speech.reason());
            return;
        }
        queue.say(text);
    }

    public void stopSpeaking() {
        speech.stop();
        setState(State.IDLE);
    }

    /**
     * Wake word listening over a set of phrases: the phrase that matched decides which voice answers, and whatever
     * followed it is the command. Opt-in and off by default, and the interface says so while it runs.
     */
    public void startWakeWord(java.util.List<String> phrases, java.util.function.Consumer<WakeWord.Hit> onWake) {
        if (wakeRunning || phrases == null || phrases.isEmpty()) return;
        wakeRunning = true;
        wakeThread = new Thread(() -> {
            while (wakeRunning) {
                listenOnce(text -> {
                    WakeWord.Hit hit = WakeWord.match(text, phrases);
                    if (hit != null) onWake.accept(hit);
                }, err -> { });
                try { Thread.sleep(400); } catch (InterruptedException e) { return; }
            }
        }, "ryxo-wake-word");
        wakeThread.setDaemon(true);
        wakeThread.start();
        Log.info("voice", "wake word listening for " + phrases.size() + " phrase(s)");
    }

    /** Wake word listening is opt-in and off by default. It says so in the interface while it runs. */
    public void startWakeWord(String word, Consumer<String> onWake) {
        if (wakeRunning) return;
        wakeRunning = true;
        wakeThread = new Thread(() -> {
            while (wakeRunning) {
                listenOnce(text -> {
                    if (text.toLowerCase().contains(word.toLowerCase())) onWake.accept(text);
                }, err -> { });
                try { Thread.sleep(400); } catch (InterruptedException e) { return; }
            }
        }, "ryxo-wake-word");
        wakeThread.setDaemon(true);
        wakeThread.start();
        Log.info("voice", "wake word listening started for '" + word + "'");
    }

    public void stopWakeWord() {
        wakeRunning = false;
        microphone.stop();
        if (wakeThread != null) wakeThread.interrupt();
        wakeThread = null;
    }

    public boolean wakeWordRunning() { return wakeRunning; }
}
