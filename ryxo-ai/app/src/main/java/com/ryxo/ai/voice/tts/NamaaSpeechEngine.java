package com.ryxo.ai.voice.tts;

import com.ryxo.ai.core.Util;
import com.ryxo.ai.voice.SpeechEngine;
import com.ryxo.ai.voice.VoiceProfile;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Lisa speaking through the NAMAA Egyptian Arabic model, locally.
 *
 * This is an adapter, not the engine: it starts a Python worker that holds the model, asks it for one passage at a
 * time and plays the WAV that comes back. Every failure is reported with its reason, never as silence that looks
 * like success.
 */
public final class NamaaSpeechEngine implements SpeechEngine {

    /**
     * The spoken-text layer: what the engine is given, as opposed to what the application wrote. Set once at start-up;
     * null means the text is spoken exactly as written.
     */
    private static volatile com.ryxo.ai.voice.SpokenText spoken;

    public static void useSpokenText(com.ryxo.ai.voice.SpokenText s) {
        spoken = s;
    }

    private final NamaaModelManager manager;
    private final String pythonOverride;
    private volatile Process worker;
    private volatile boolean speaking;
    /** Counts utterances. A run only keeps going while its own number is still the current one. */
    private final java.util.concurrent.atomic.AtomicLong session = new java.util.concurrent.atomic.AtomicLong();
    /** The sentence being generated ahead, so a stop can cancel it instead of letting it finish. */
    private volatile java.util.concurrent.Future<Path> pending;
    private volatile String lastError = "";

    public NamaaSpeechEngine(NamaaModelManager manager) {
        this(manager, System.getenv("RYXO_AI_PYTHON"));
    }

    public NamaaSpeechEngine(NamaaModelManager manager, String pythonOverride) {
        this.manager = manager;
        this.pythonOverride = pythonOverride;
    }

    public NamaaModelManager manager() { return manager; }

    public Path python() {
        if (pythonOverride != null && !pythonOverride.isBlank()) {
            Path p = Paths.get(pythonOverride);
            if (Files.isExecutable(p)) return p;
        }
        Path venv = manager.folder().resolve("venv/bin/python");
        if (Files.isExecutable(venv)) return venv;
        Path venvWin = manager.folder().resolve("venv/Scripts/python.exe");
        if (Files.isExecutable(venvWin)) return venvWin;
        for (String name : new String[]{"python3", "python"}) {
            Path found = which(name);
            if (found != null) return found;
        }
        return null;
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

    @Override public boolean available() { return manager.installed() && python() != null; }

    @Override public String mechanism() {
        Path py = python();
        return "NAMAA Egyptian Arabic speech, locally" + (py == null ? "" : " (" + py.getFileName() + ")");
    }

    @Override public String reason() {
        if (!lastError.isEmpty()) return lastError;
        List<String> problems = manager.verify();
        if (!problems.isEmpty()) return String.join("; ", problems);
        if (python() == null) {
            return "Python was not found, so the speech model cannot start. Install Python 3.10 or newer with the "
                    + "chatterbox package, or point RYXO_AI_PYTHON at it.";
        }
        return "";
    }

    @Override public boolean speaking() { return speaking; }

    /** The checkpoint's own speaker is male: the publisher ships one builtin voice and it is a man's. */
    @Override public String builtinPersona() { return "male"; }

    @Override
    public void speak(String text, VoiceProfile profile, String languageCode) throws Exception {
        if (!available()) throw new IOException(reason());
        com.ryxo.ai.voice.SpokenText layer = spoken;
        if (layer != null) {
            // Ask for a rewrite of anything not seen before, then speak whatever is known now. Nothing waits.
            layer.request(text);
            text = layer.speakable(text);
        }
        List<String> parts = ArabicTextNormalizer.chunks(text, 220);
        if (parts.isEmpty()) return;
        lastError = "";
        final long token = session.incrementAndGet();
        speaking = true;
        Thread t = new Thread(() -> run(parts, token, profile), "ryxo-speech");
        t.setDaemon(true);
        t.start();
    }

    private void run(List<String> parts, long token, VoiceProfile profile) {
        Path script;
        try {
            script = workerScript();
        } catch (IOException e) {
            lastError = "the speech worker script could not be written: " + e.getMessage();
            speaking = false;
            return;
        }
        java.util.concurrent.ExecutorService prep = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ryxo-speech-prep");
            t.setDaemon(true);
            return t;
        });
        java.util.concurrent.Future<Path> next = null;
        try {
            for (int i = 0; i < parts.size(); i++) {
                // A stop, or a newer utterance, ends this run: its number is no longer the current one.
                if (!speaking || token != session.get()) break;
                Path wav;
                try {
                    wav = next != null ? next.get() : synthesize(script, parts.get(i));
                } catch (Exception e) {
                    lastError = "the speech model could not generate audio: " + e.getMessage();
                    return;
                }
                next = null;
                pending = null;
                // The next sentence is generated while this one is playing, so the pause between sentences is the
                // output device's own buffer instead of a whole model run.
                if (i + 1 < parts.size()) {
                    final String following = parts.get(i + 1);
                    next = prep.submit(() -> synthesize(script, following));
                    pending = next;
                }
                try {
                    play(wav, profile);
                } catch (Exception e) {
                    lastError = "the generated audio could not be played: " + e.getMessage();
                    return;
                } finally {
                    try { Files.deleteIfExists(wav); } catch (IOException ignored) { }
                }
            }
        } finally {
            prep.shutdownNow();
            if (next != null && next.isDone() && !next.isCancelled()) {
                try { Files.deleteIfExists(next.get()); } catch (Exception ignored) { }
            }
            pending = null;
            // Only the current utterance may clear the flag; an older run must not silence a newer one.
            if (token == session.get()) speaking = false;
        }
    }

    private Path synthesize(Path script, String text) throws Exception {
        Path wav = Files.createTempFile("ryxo-speech-", ".wav");
        Path py = python();
        if (py == null) throw new IOException(reason());
        ProcessBuilder pb = new ProcessBuilder(py.toString(), script.toString(), wav.toString());
        pb.environment().put("RYXO_TTS_DEVICE", System.getenv().getOrDefault("RYXO_TTS_DEVICE", "cpu"));
        pb.redirectErrorStream(true);
        Process p = pb.start();
        worker = p;
        try (OutputStream in = p.getOutputStream()) {
            in.write(text.getBytes(StandardCharsets.UTF_8));
        }
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(300, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("the speech worker did not finish in five minutes");
        }
        if (p.exitValue() != 0 || !Files.exists(wav) || Files.size(wav) < 1024) {
            throw new IOException(output.trim().isEmpty() ? "the worker exited with code " + p.exitValue() : output.trim());
        }
        return wav;
    }

    private void play(Path wav, VoiceProfile profile) throws Exception {
        // The device is asked what it accepts and the stream is converted to that: the model's 24 kHz WAV is not a
        // format every sound card offers, and opening it as it came out of the model was the reason nothing played.
        AudioOut.play(wav, () -> speaking, pace(profile));
    }

    /** The profile's speed relative to the default profile. Clamped so no profile makes speech unintelligible. */
    public static double pace(VoiceProfile profile) {
        if (profile == null) return 1.0;
        double ratio = profile.wordsPerMinute / 168.0;
        return Math.max(0.75, Math.min(1.35, ratio));
    }

    @Override
    public void stop() {
        session.incrementAndGet();
        speaking = false;
        java.util.concurrent.Future<Path> ahead = pending;
        pending = null;
        // The sentence generated ahead is cancelled rather than left to finish a model run nobody will hear.
        if (ahead != null && !ahead.isDone()) ahead.cancel(true);
        // Closing the open line is what stops the sound now; the flag alone left the sentence already handed to the
        // device playing to its end.
        AudioOut.stop();
        Process p = worker;
        if (p != null && p.isAlive()) p.destroy();
    }

    private Path workerScript() throws IOException {
        Path script = manager.folder().resolve("worker.py");
        String code = String.join("\n",
                "import os, sys",
                "import torch, torchaudio as ta",
                "ckpt = os.path.dirname(os.path.abspath(__file__))",
                "out = sys.argv[1]",
                "text = sys.stdin.read()",
                "device = os.environ.get('RYXO_TTS_DEVICE', 'cpu')",
                "errors = []",
                "model = None",
                "try:",
                "    from chatterbox.mtl_tts import ChatterboxMultilingualTTS as M",
                "except Exception as e:",
                "    sys.stderr.write('chatterbox is not installed: %s' % e); sys.exit(2)",
                "for attempt in ('from_local', 'from_pretrained'):",
                "    try:",
                "        model = getattr(M, attempt)(ckpt, device=device) if attempt == 'from_local' else M.from_pretrained(device=device)",
                "        break",
                "    except Exception as e:",
                "        errors.append('%s: %s' % (attempt, e))",
                "if model is None:",
                "    sys.stderr.write('; '.join(errors)); sys.exit(3)",
                "wav = model.generate(text, language_id='ar')",
                "ta.save(out, wav, model.sr)",
                "");
        Util.writeText(script, code);
        return script;
    }
}
