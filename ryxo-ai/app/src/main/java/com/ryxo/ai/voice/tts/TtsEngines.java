package com.ryxo.ai.voice.tts;

import com.ryxo.ai.voice.SpeechEngine;

import java.nio.file.Path;

/** Chooses Lisa's voice: the Egyptian model when it is installed and can start, the system voice otherwise. */
public final class TtsEngines {

    private TtsEngines() {}

    public static NamaaSpeechEngine namaa(Path modelsRoot) {
        return new NamaaSpeechEngine(new NamaaModelManager(TtsModelManifest.namaa(), modelsRoot));
    }

    public static SpeechEngine detect(Path modelsRoot) {
        NamaaSpeechEngine namaa = namaa(modelsRoot);
        if (namaa.available()) return namaa;
        return CommandSpeechEngine.detect();
    }
}
