package com.ryxo.ai.image;

import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.engine.RuntimeCatalog;
import com.ryxo.ai.engine.RuntimeComponent;
import com.ryxo.ai.engine.RuntimeManager;
import com.ryxo.ai.models.Downloader;
import com.ryxo.ai.models.ModelFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Image generation through stable-diffusion.cpp and a licensed image model the user downloaded.
 *
 * A text model cannot make pictures, so this is a separate runtime and a separate model, both optional and both
 * verified before use. When either is missing the interface says image generation is not available instead of
 * pretending, and text chat keeps working.
 */
public final class ImageService {

    public enum State { READY, NO_RUNTIME, NO_MODEL, ERROR }

    private final RuntimeManager runtimes;
    private final RuntimeCatalog catalog;
    private final Path modelsDir;
    private final Path outputDir;
    private volatile String lastError = "";

    public ImageService(RuntimeManager runtimes, RuntimeCatalog catalog, Path modelsDir, Path outputDir) {
        this.runtimes = runtimes;
        this.catalog = catalog;
        this.modelsDir = modelsDir;
        this.outputDir = outputDir;
    }

    public RuntimeComponent runtime() { return catalog.forPlatform("image", RuntimeCatalog.platformId(), false); }

    public RuntimeComponent model() {
        List<RuntimeComponent> models = catalog.imageModels();
        return models.isEmpty() ? null : models.get(0);
    }

    public Path modelFile() {
        RuntimeComponent m = model();
        if (m == null) return null;
        Path p = modelsDir.resolve("image").resolve(m.fileName());
        return Files.exists(p) ? p : null;
    }

    public Path binary() {
        RuntimeComponent r = runtime();
        return r == null ? null : runtimes.findBinary(r);
    }

    public State state() {
        if (binary() == null) return State.NO_RUNTIME;
        if (modelFile() == null) return State.NO_MODEL;
        return lastError.isEmpty() ? State.READY : State.ERROR;
    }

    public String message() {
        switch (state()) {
            case NO_RUNTIME:
                return "Image generation needs the stable-diffusion.cpp runtime, which is not installed. "
                        + "Install it from Models, image generation.";
            case NO_MODEL:
                return "Image generation needs a licensed image model, which is not installed. "
                        + "Install it from Models, image generation.";
            case ERROR:
                return lastError;
            default:
                RuntimeComponent m = model();
                return "Ready: " + (m == null ? "image model" : m.id) + " through stable-diffusion.cpp"
                        + (m == null ? "" : " (" + m.license + ")") + ".";
        }
    }

    /** Downloads the runtime and the image model, verifying every checksum. Blocking. */
    public boolean install(Downloader.Progress cb) {
        RuntimeComponent r = runtime();
        RuntimeComponent m = model();
        if (r == null || m == null) {
            lastError = "no image runtime or model is recorded for this platform";
            return false;
        }
        if (!runtimes.installed(r) && !runtimes.installNow(r, cb)) {
            lastError = "the image runtime could not be installed";
            return false;
        }
        try {
            Files.createDirectories(modelsDir.resolve("image"));
            Path dest = modelsDir.resolve("image").resolve(m.fileName());
            if (!Files.exists(dest) || Files.size(dest) != m.bytes) {
                Downloader.Outcome out = Downloader.fetch(new ModelFile(m.fileName(), m.url, m.bytes, m.sha256),
                        dest, new Downloader.Control(), cb);
                if (!out.ok) {
                    lastError = "the image model could not be downloaded: " + out.error;
                    return false;
                }
            }
        } catch (IOException e) {
            lastError = "the image model folder could not be created: " + e.getMessage();
            return false;
        }
        lastError = "";
        return state() == State.READY;
    }

    /** Generates one image and returns the PNG path. Throws with the runtime's own words when it fails. */
    public Path generate(String prompt, int steps, int width, int height, long seed) throws Exception {
        if (state() != State.READY) throw new IOException(message());
        Files.createDirectories(outputDir);
        Path out = outputDir.resolve("image-" + Util.shortId() + ".png");
        List<String> cmd = new ArrayList<String>();
        cmd.add(binary().toString());
        cmd.add("-m");
        cmd.add(modelFile().toString());
        cmd.add("-p");
        cmd.add(prompt);
        cmd.add("-o");
        cmd.add(out.toString());
        cmd.add("--steps");
        cmd.add(Integer.toString(steps));
        cmd.add("-W");
        cmd.add(Integer.toString(width));
        cmd.add("-H");
        cmd.add(Integer.toString(height));
        cmd.add("-s");
        cmd.add(Long.toString(seed));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        Path binDir = binary().toAbsolutePath().getParent();
        if (binDir != null) {
            String key = System.getProperty("os.name", "").toLowerCase().contains("win") ? "PATH" : "LD_LIBRARY_PATH";
            String existing = pb.environment().get(key);
            pb.environment().put(key, binDir.toString() + (existing == null || existing.isEmpty() ? "" : ":" + existing));
            pb.directory(binDir.toFile());
        }
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(1800, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("image generation did not finish in thirty minutes");
        }
        if (!Files.exists(out)) {
            lastError = output.trim().isEmpty() ? "the image runtime produced nothing" : Util.ellipsis(output.trim(), 400);
            throw new IOException(lastError);
        }
        Log.info("image", "generated " + out.getFileName() + " (" + Files.size(out) + " bytes)");
        return out;
    }
}
