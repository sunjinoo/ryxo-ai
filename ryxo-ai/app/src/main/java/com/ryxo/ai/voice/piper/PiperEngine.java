package com.ryxo.ai.voice.piper;

import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.engine.Archives;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeComponent;
import com.ryxo.ai.models.Downloader;
import com.ryxo.ai.models.ModelFile;
import com.ryxo.ai.voice.SpeechEngine;
import com.ryxo.ai.voice.VoiceProfile;
import com.ryxo.ai.voice.tts.ArabicTextNormalizer;
import com.ryxo.ai.voice.tts.AudioOut;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Lisa speaking with one of the eight voices, on this machine, with no account and no service.
 *
 * The engine is piper: one native binary per platform, released under the MIT licence, which reads a voice model and
 * writes a WAV file. A voice is one ONNX file plus its configuration, published with a size and a checksum that are
 * both checked before it is used. Neither the runtime nor any voice is bundled: the page states the size and the
 * licence, and nothing is downloaded until someone asks for it.
 *
 * Every utterance is written to the voice folder as a WAV file and logged with the voice that made it, so a claim
 * about which voice spoke can be checked against the file and the log instead of taken on trust.
 */
public final class PiperEngine implements SpeechEngine {

    private final RuntimeCatalog catalog;
    private final Path runtimesDir;
    private final Path modelsDir;
    private final Path outDir;
    private volatile Process current;
    private volatile boolean speaking;
    private volatile String lastError = "";

    public PiperEngine(RuntimeCatalog catalog, Path runtimesDir, Path modelsDir, Path outDir) {
        this.catalog = catalog;
        this.runtimesDir = runtimesDir;
        this.modelsDir = modelsDir;
        this.outDir = outDir;
    }

    public RuntimeCatalog catalog() { return catalog; }

    public RuntimeComponent runtime() { return catalog.voiceRuntime(RuntimeCatalog.platformId()); }

    public Path runtimeDir() {
        RuntimeComponent rt = runtime();
        return rt == null ? null : runtimesDir.resolve(rt.id).resolve(rt.version);
    }

    public Path binary() {
        RuntimeComponent rt = runtime();
        Path dir = runtimeDir();
        if (rt == null || dir == null) return null;
        Path b = dir.resolve(rt.binary);
        return Files.isRegularFile(b) ? b : null;
    }

    public boolean runtimeInstalled() { return binary() != null; }

    /** Where one voice's files live: one folder per voice and revision, so two voices never share a file. */
    public Path voiceDir(VoiceProfile p) {
        RuntimeComponent c = p == null ? null : catalog.voiceModel(p.componentId);
        return c == null ? null : modelsDir.resolve("voices").resolve(c.id).resolve(c.version);
    }

    public Path modelFile(VoiceProfile p) {
        RuntimeComponent c = p == null ? null : catalog.voiceModel(p.componentId);
        Path dir = voiceDir(p);
        return c == null || dir == null ? null : dir.resolve(onnxName(c));
    }

    public Path configFile(VoiceProfile p) {
        RuntimeComponent c = p == null ? null : catalog.voiceModel(p.componentId);
        Path dir = voiceDir(p);
        return c == null || dir == null ? null : dir.resolve(onnxName(c) + ".json");
    }

    private static String onnxName(RuntimeComponent c) {
        String name = c.fileName();
        int q = name.indexOf('?');
        return q < 0 ? name : name.substring(0, q);
    }

    public boolean voiceInstalled(VoiceProfile p) {
        Path m = modelFile(p);
        Path c = configFile(p);
        if (m == null || c == null) return false;
        RuntimeComponent comp = catalog.voiceModel(p.componentId);
        try {
            return Files.isRegularFile(m) && Files.isRegularFile(c)
                    && (comp.bytes <= 0 || Files.size(m) == comp.bytes)
                    && (comp.configBytes <= 0 || Files.size(c) == comp.configBytes);
        } catch (IOException e) {
            return false;
        }
    }

    /** Downloads the speech runtime for this machine and unpacks it. Blocking; call it from a worker thread. */
    public boolean installRuntime(Downloader.Progress cb) {
        RuntimeComponent rt = runtime();
        if (rt == null) {
            lastError = "No speech runtime is recorded for " + RuntimeCatalog.platformId() + ".";
            return false;
        }
        try {
            Files.createDirectories(runtimesDir);
            Path cache = runtimesDir.resolve(".cache");
            Files.createDirectories(cache);
            Path archive = cache.resolve(rt.fileName());
            Downloader.Outcome out = Downloader.fetch(new ModelFile(rt.fileName(), rt.url, rt.bytes, rt.sha256),
                    archive, new Downloader.Control(), cb);
            if (!out.ok) {
                lastError = "The speech runtime did not download: " + out.error;
                return false;
            }
            Path target = runtimeDir();
            Util.deleteTree(target);
            Files.createDirectories(target);
            Archives.extract(archive, target);
            makeExecutable(target);
            Log.info("voice", "speech runtime installed: " + rt.id + " " + rt.version + " in " + target);
            return runtimeInstalled();
        } catch (Exception e) {
            lastError = "The speech runtime could not be installed: " + e.getMessage();
            Log.error("voice", "speech runtime install failed", e);
            return false;
        }
    }

    /** Downloads one voice: its model and its configuration, both checked against the publisher's checksums. */
    public boolean installVoice(VoiceProfile p, Downloader.Progress cb) {
        RuntimeComponent c = p == null ? null : catalog.voiceModel(p.componentId);
        if (c == null) {
            lastError = "This build has no record for that voice.";
            return false;
        }
        Path dir = voiceDir(p);
        try {
            Files.createDirectories(dir);
            String name = onnxName(c);
            Downloader.Outcome a = Downloader.fetch(new ModelFile(name, c.url, c.bytes, c.sha256),
                    dir.resolve(name), new Downloader.Control(), cb);
            if (!a.ok) {
                lastError = "The voice " + c.displayName + " did not download: " + a.error;
                return false;
            }
            Downloader.Outcome b = Downloader.fetch(
                    new ModelFile(name + ".json", c.configUrl, c.configBytes, c.configSha256),
                    dir.resolve(name + ".json"), new Downloader.Control(), cb);
            if (!b.ok) {
                lastError = "The voice " + c.displayName + " is missing its configuration: " + b.error;
                return false;
            }
            Log.info("voice", "voice installed: " + c.id + " (" + c.displayName + ", " + c.gender + ", reads "
                    + c.languagesText() + ") in " + dir);
            return voiceInstalled(p);
        } catch (Exception e) {
            lastError = "The voice " + c.displayName + " could not be installed: " + e.getMessage();
            Log.error("voice", "voice install failed", e);
            return false;
        }
    }

    /** The first voice of this set that is downloaded, so speech works as soon as one voice is there. */
    public VoiceProfile anyInstalled() {
        for (VoiceProfile p : VoiceProfile.ALL) if (voiceInstalled(p)) return p;
        return null;
    }

    public String lastError() { return lastError; }

    @Override public boolean available() { return runtimeInstalled() && anyInstalled() != null; }

    @Override public String mechanism() {
        RuntimeComponent rt = runtime();
        VoiceProfile p = anyInstalled();
        return "Piper" + (rt == null ? "" : " " + rt.version) + " on this machine"
                + (p == null ? "" : ", " + p.name + "'s voice");
    }

    @Override public String reason() {
        if (!lastError.isEmpty()) return lastError;
        if (runtime() == null) return "No speech runtime is recorded for this machine.";
        if (!runtimeInstalled()) {
            return "The speech runtime is not installed (" + Util.humanBytes(runtime().bytes)
                    + ", " + runtime().license + "). The Voice page installs it when you ask.";
        }
        if (anyInstalled() == null) return "No voice is downloaded yet. The Voice page lists the eight voices.";
        return "";
    }

    @Override public boolean speaking() { return speaking; }

    @Override public String builtinPersona() {
        VoiceProfile p = anyInstalled();
        return p == null ? "female" : p.persona;
    }

    /**
     * Speaks one passage with the chosen voice. A voice that does not read the language is refused with the reason,
     * never handed text it would turn into noise.
     */
    @Override
    public void speak(String text, VoiceProfile profile, String languageCode) throws Exception {
        if (!available()) throw new IOException(reason());
        VoiceProfile p = profile == null ? anyInstalled() : profile;
        if (p == null) throw new IOException(reason());
        if (!voiceInstalled(p)) {
            throw new IOException("The voice " + p.name + " is not downloaded yet (" + Util.humanBytes(p.bytes)
                    + ", " + p.license + ").");
        }
        String lang = languageCode == null || languageCode.isEmpty() ? "ar" : languageCode;
        if (!p.reads(lang)) {
            VoiceProfile other = VoiceProfile.firstReading(lang);
            throw new IOException("The voice " + p.name + " reads " + p.languagesText() + " only, not "
                    + (lang.startsWith("ar") ? "Arabic" : lang) + "."
                    + (other == null ? "" : " Choose " + other.name + " for that."));
        }
        List<String> parts = ArabicTextNormalizer.chunks(text, 240);
        if (parts.isEmpty()) return;
        speaking = true;
        try {
            for (String part : parts) {
                if (!speaking) break;
                Path wav = synthesize(part, p, lang);
                AudioOut.play(wav, () -> speaking);
            }
        } finally {
            speaking = false;
        }
    }

    /**
     * Writes one passage to a WAV file with the chosen voice and returns the file. The file name carries the voice,
     * and the log line names the voice, the language and the file, so both can be checked afterwards.
     */
    public Path synthesize(String text, VoiceProfile p, String languageCode) throws Exception {
        Path bin = binary();
        if (bin == null) throw new IOException(reason());
        Path model = modelFile(p);
        Path config = configFile(p);
        if (model == null || config == null || !voiceInstalled(p)) {
            throw new IOException("The voice " + p.name + " is not downloaded yet.");
        }
        Files.createDirectories(outDir);
        String stamp = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
                .format(java.time.LocalDateTime.now());
        Path wav = outDir.resolve(p.id + "-" + stamp + ".wav");
        List<String> cmd = new ArrayList<String>();
        cmd.add(bin.toString());
        cmd.add("--model"); cmd.add(model.toString());
        cmd.add("--config"); cmd.add(config.toString());
        Path espeak = runtimeDir().resolve("espeak-ng-data");
        if (Files.isDirectory(espeak)) { cmd.add("--espeak_data"); cmd.add(espeak.toString()); }
        cmd.add("--output_file"); cmd.add(wav.toString());
        // Pace is the one thing the old six "profiles" really changed, so it stays available as a setting on the
        // engine rather than as a pretend voice.
        cmd.add("--length_scale"); cmd.add("1.0");
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(runtimeDir().toFile());
        pb.redirectErrorStream(true);
        Process proc = pb.start();
        current = proc;
        try (OutputStream in = proc.getOutputStream()) {
            in.write(text.getBytes(StandardCharsets.UTF_8));
        }
        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean done = proc.waitFor(180, TimeUnit.SECONDS);
        int code = done ? proc.exitValue() : -1;
        if (!done) proc.destroyForcibly();
        if (code != 0 || !Files.isRegularFile(wav) || Files.size(wav) <= 44) {
            throw new IOException("The voice " + p.name + " did not produce sound (" + code + "): "
                    + output.replace('\n', ' ').trim());
        }
        Log.info("voice", "spoke " + languageCode + " with " + p.id + " (" + p.name + ", " + p.persona + ") -> "
                + wav.getFileName() + " " + Files.size(wav) + " bytes");
        return wav;
    }

    @Override
    public void stop() {
        speaking = false;
        AudioOut.stop();
        Process p = current;
        if (p != null && p.isAlive()) p.destroy();
    }

    private static void makeExecutable(Path root) {
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) return;
        try (var stream = Files.walk(root)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (!Files.isRegularFile(p)) continue;
                String name = p.getFileName().toString();
                if (name.contains(".")) continue;
                try { p.toFile().setExecutable(true, false); } catch (RuntimeException ignored) { }
            }
        } catch (IOException ignored) { }
    }
}
