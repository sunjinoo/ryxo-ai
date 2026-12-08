package com.ryxo.ai.voice;

import com.ryxo.ai.core.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Speech recognition through whisper.cpp, with the model the user installed. The audio goes to a temporary file that
 * is deleted straight after the recogniser reads it; nothing is uploaded anywhere.
 */
public final class RecognitionEngine {

    private final String recogniser;
    private final String model;
    private final String reason;

    private RecognitionEngine(String recogniser, String model, String reason) {
        this.recogniser = recogniser;
        this.model = model;
        this.reason = reason;
    }

    public static RecognitionEngine detect(Path runtimesDir, Path modelsDir) {
        String whisper = findWhisper(runtimesDir);
        String model = findModel(modelsDir);
        if (whisper != null && model == null) {
            return new RecognitionEngine(whisper, null,
                    "whisper.cpp is installed but no speech model is. Download one from Settings, Lisa voice.");
        }
        if (whisper != null) return new RecognitionEngine(whisper, model, "");
        for (String name : new String[]{"vosk-transcriber", "pocketsphinx_continuous"}) {
            Path p = which(name);
            if (p != null) return new RecognitionEngine(p.toString(), null, "");
        }
        return new RecognitionEngine(null, null,
                "No speech recogniser was found. Install the whisper.cpp runtime and a speech model from Settings, Lisa voice.");
    }

    public boolean available() { return recogniser != null && (model != null || !needsModel()); }

    public String mechanism() {
        if (recogniser == null) return "no recogniser";
        String name = new File(recogniser).getName();
        return name + (model == null ? "" : " with " + new File(model).getName());
    }

    public String reason() { return reason; }

    private boolean needsModel() {
        return recogniser != null && new File(recogniser).getName().startsWith("whisper");
    }

    private static String findWhisper(Path runtimesDir) {
        String env = System.getenv("RYXO_AI_WHISPER_CLI");
        if (env != null && !env.isBlank() && Files.isExecutable(Paths.get(env))) return env;
        if (runtimesDir != null && Files.isDirectory(runtimesDir)) {
            try (var stream = Files.walk(runtimesDir, 5)) {
                for (Path p : (Iterable<Path>) stream::iterator) {
                    String n = p.getFileName().toString();
                    if ((n.equals("whisper-cli") || n.equals("whisper-cli.exe")) && Files.isRegularFile(p)) return p.toString();
                }
            } catch (IOException ignored) { }
        }
        for (String name : new String[]{"whisper-cli", "whisper-cpp"}) {
            Path p = which(name);
            if (p != null) return p.toString();
        }
        return null;
    }

    private static String findModel(Path modelsDir) {
        String env = System.getenv("RYXO_AI_WHISPER_MODEL");
        if (env != null && !env.isBlank() && Files.isRegularFile(Paths.get(env))) return env;
        if (modelsDir == null || !Files.isDirectory(modelsDir)) return null;
        try (var stream = Files.walk(modelsDir, 4)) {
            Path best = null;
            for (Path p : (Iterable<Path>) stream::iterator) {
                String n = p.getFileName().toString();
                if (!n.startsWith("ggml-") || !n.endsWith(".bin")) continue;
                if (best == null || preference(n) > preference(best.getFileName().toString())) best = p;
            }
            return best == null ? null : best.toString();
        } catch (IOException e) {
            return null;
        }
    }

    /** Highest quality first, as the owner asked: large-v3, then turbo, then medium, then small. */
    private static int preference(String name) {
        if (name.contains("large-v3-turbo")) return 3;
        if (name.contains("large-v3")) return 4;
        if (name.contains("medium")) return 2;
        if (name.contains("small")) return 1;
        return 0;
    }

    private static Path which(String name) {
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String dir : path.split(File.pathSeparator)) {
            Path candidate = Paths.get(dir, name);
            if (Files.isExecutable(candidate)) return candidate;
        }
        return null;
    }

    /** Transcribes a 16 kHz mono WAV and returns the text. Throws with the recogniser's own message on failure. */
    public String transcribe(Path wav, String languageCode) throws IOException, InterruptedException {
        if (!available()) throw new IOException(reason());
        String name = new File(recogniser).getName();
        List<String> cmd = new ArrayList<String>();
        if (name.startsWith("whisper")) {
            Path out = Files.createTempFile("ryxo-asr-", "");
            Files.deleteIfExists(out);
            cmd.add(recogniser);
            cmd.add("-m");
            cmd.add(model);
            cmd.add("-f");
            cmd.add(wav.toString());
            cmd.add("-l");
            cmd.add(languageCode == null || languageCode.isEmpty() ? "auto" : languageCode);
            cmd.add("-otxt");
            cmd.add("-of");
            cmd.add(out.toString());
            cmd.add("-nt");
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(600, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("the recogniser did not finish in ten minutes");
            }
            Path txt = Paths.get(out.toString() + ".txt");
            if (Files.exists(txt)) {
                String text = Files.readString(txt).trim();
                Files.deleteIfExists(txt);
                return text;
            }
            throw new IOException(output.trim().isEmpty() ? "the recogniser produced no text" : output.trim());
        }
        cmd.add(recogniser);
        cmd.add(wav.toString());
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor(600, TimeUnit.SECONDS);
        return output.trim();
    }
}
