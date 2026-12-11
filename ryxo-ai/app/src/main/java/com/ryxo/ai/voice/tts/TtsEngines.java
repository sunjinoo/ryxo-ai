package com.ryxo.ai.voice.tts;

import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.voice.SpeechEngine;
import com.ryxo.ai.voice.piper.PiperEngine;

import java.nio.file.Path;

/**
 * Chooses Lisa's voice: one of the eight downloaded voices when the speech runtime is installed, the Egyptian model
 * when that is installed instead, and the operating system's own voice when neither is.
 *
 * The order matters. A downloaded voice is a real speaker the person chose by name; the Egyptian model is one voice
 * for everything; the system voice is the last resort and says so on the page.
 */
public final class TtsEngines {

    private TtsEngines() {}

    public static NamaaSpeechEngine namaa(Path modelsRoot) {
        return new NamaaSpeechEngine(new NamaaModelManager(TtsModelManifest.namaa(), modelsRoot));
    }

    public static PiperEngine piper(Path runtimesRoot, Path modelsRoot) {
        Path out = modelsRoot.getParent() == null ? modelsRoot.resolve("voice-out")
                : modelsRoot.getParent().resolve("voice-out");
        return new PiperEngine(RuntimeCatalog.load(), runtimesRoot, modelsRoot, out);
    }

    public static SpeechEngine detect(Path runtimesRoot, Path modelsRoot) {
        PiperEngine piper = piper(runtimesRoot, modelsRoot);
        if (piper.available()) return piper;
        NamaaSpeechEngine namaa = namaa(modelsRoot);
        if (namaa.available()) return namaa;
        return CommandSpeechEngine.detect();
    }
}
