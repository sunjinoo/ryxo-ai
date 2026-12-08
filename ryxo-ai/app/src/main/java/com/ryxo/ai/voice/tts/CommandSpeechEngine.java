package com.ryxo.ai.voice.tts;

import com.ryxo.ai.core.Log;
import com.ryxo.ai.voice.SpeechEngine;
import com.ryxo.ai.voice.VoiceProfile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** The operating system's own voice, used only when the Egyptian model is not installed. */
public final class CommandSpeechEngine implements SpeechEngine {

    private final String command;
    private final String mechanism;
    private volatile Process current;
    private volatile boolean speaking;

    private CommandSpeechEngine(String command, String mechanism) {
        this.command = command;
        this.mechanism = mechanism;
    }

    public static SpeechEngine detect() {
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
            Path ps = Paths.get("C:/Windows/System32/WindowsPowerShell/v1.0/powershell.exe");
            if (Files.isExecutable(ps)) return new CommandSpeechEngine("powershell", "the Windows system voice");
            return new CommandSpeechEngine("", "");
        }
        for (String name : new String[]{"espeak-ng", "espeak"}) {
            Path p = which(name);
            if (p != null) return new CommandSpeechEngine(p.toString(), "the system voice (" + name + ")");
        }
        Path say = which("say");
        if (say != null) return new CommandSpeechEngine(say.toString(), "the macOS system voice (say)");
        return new CommandSpeechEngine("", "");
    }

    private static Path which(String name) {
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String dir : path.split(java.io.File.pathSeparator)) {
            Path candidate = Paths.get(dir, name);
            if (Files.isExecutable(candidate)) return candidate;
        }
        return null;
    }

    @Override public boolean available() { return !command.isEmpty(); }

    @Override public String mechanism() { return mechanism; }

    @Override public String reason() { return available() ? "" : "No system voice was found on this machine."; }

    @Override public boolean speaking() { return speaking; }

    @Override
    public void speak(String text, VoiceProfile profile, String languageCode) throws Exception {
        if (!available()) throw new IOException(reason());
        String clean = ArabicTextNormalizer.normalize(text);
        List<String> cmd = new ArrayList<String>();
        if (command.endsWith("powershell")) {
            cmd.add(command);
            cmd.add("-NoProfile");
            cmd.add("-Command");
            cmd.add("Add-Type -AssemblyName System.Speech; $s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                    + "$s.Rate = " + Math.max(-10, Math.min(10, (profile.wordsPerMinute - 168) / 20)) + "; $s.Speak('"
                    + clean.replace("'", "''") + "')");
        } else if (command.endsWith("say")) {
            cmd.add(command);
            cmd.add("-r");
            cmd.add(Integer.toString(profile.wordsPerMinute));
            cmd.add(clean);
        } else {
            cmd.add(command);
            cmd.add("-s");
            cmd.add(Integer.toString(profile.wordsPerMinute));
            cmd.add("-p");
            cmd.add(Integer.toString(profile.pitch));
            if (languageCode != null && !languageCode.isEmpty()) {
                cmd.add("-v");
                cmd.add(languageCode);
            }
            cmd.add(clean);
        }
        speaking = true;
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        current = p;
        Thread t = new Thread(() -> {
            try {
                p.getInputStream().readAllBytes();
                p.waitFor(120, TimeUnit.SECONDS);
            } catch (Exception e) {
                Log.warn("tts", "system voice failed: " + e.getMessage());
            } finally {
                speaking = false;
            }
        }, "ryxo-system-voice");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void stop() {
        speaking = false;
        Process p = current;
        if (p != null && p.isAlive()) p.destroy();
    }
}
