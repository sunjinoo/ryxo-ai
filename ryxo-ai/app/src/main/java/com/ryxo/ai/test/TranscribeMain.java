package com.ryxo.ai.test;

import com.ryxo.ai.voice.AudioFileTranscriber;
import com.ryxo.ai.voice.RecognitionEngine;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Runs a real transcription through the application's own pipeline from the command line.
 *
 * <p>It exists so the audio tool can be checked on a machine with a recogniser installed, without a window: the
 * arguments are the runtimes folder, the models folder, the audio file, and the language.
 */
public final class TranscribeMain {

    private TranscribeMain() { }

    public static void main(String[] args) throws Exception {
        Path runtimes = Paths.get(args[0]);
        Path models = Paths.get(args[1]);
        Path audio = Paths.get(args[2]);
        String language = args.length > 3 ? args[3] : "ar";
        RecognitionEngine engine = RecognitionEngine.detect(runtimes, models);
        System.out.println("engine.available=" + engine.available());
        System.out.println("engine.mechanism=" + engine.mechanism());
        System.out.println("engine.reason=" + engine.reason());
        AudioFileTranscriber.Result result = AudioFileTranscriber.transcribe(audio, language, engine);
        System.out.println("result.ok=" + result.ok);
        System.out.println("result.converted=" + result.converted);
        System.out.println("result.format=" + result.format);
        System.out.println("result.why=" + result.why);
        System.out.println("result.text=" + result.text);
        // The page puts this string on the label, so a headless run prints what a person would see.
        System.out.println("page.shows=" + result.summary());
    }
}
