package com.ryxo.ai.engine;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.models.ModelFile;
import com.ryxo.ai.models.ModelSpec;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Chat through llama.cpp's llama-server, over its local HTTP API.
 *
 * The runtime and the model are separate downloads; this class starts the server on a loopback port, waits until it
 * reports ready, and streams tokens back. When the runtime is missing it says so and never fabricates a reply.
 */
public final class LlamaCppEngine implements InferenceEngine {

    private final Path runtimeDir;
    private volatile Process server;
    private volatile int port;
    private volatile ModelSpec loadedSpec;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile String lastError = "";
    private volatile HttpURLConnection activeConnection;

    public LlamaCppEngine(Path runtimeDir) {
        this.runtimeDir = runtimeDir;
    }

    @Override public String id() { return "llama.cpp"; }

    @Override public String name() { return "llama.cpp llama-server"; }

    /** Set at start-up so an encrypted runtime can be reached. */
    public static RuntimeManager resolver;

    /** Set at start-up so an encrypted engine file is opened through the same resolver as everything else. */
    public static com.ryxo.ai.models.ModelManager models;

    public Path binary() {
        String override = System.getenv("RYXO_AI_LLAMA_SERVER");
        if (override != null && !override.isBlank()) {
            Path p = java.nio.file.Paths.get(override);
            if (Files.isExecutable(p)) return p;
        }
        String[] names = {"llama-server", "llama-server.exe"};
        for (String n : names) {
            Path p = runtimeDir.resolve(n);
            if (Files.isExecutable(p)) return p;
            // release archives unpack into a nested folder
            try (var stream = Files.walk(runtimeDir, 5)) {
                for (Path c : (Iterable<Path>) stream::iterator) {
                    if (c.getFileName().toString().equals(n) && Files.isExecutable(c)) return c;
                }
            } catch (IOException ignored) { }
        }
        // A runtime the installer put on disk sits encrypted, so it is reached through the runtime manager, which
        // decrypts and unpacks it into the cache.
        if (resolver != null) {
            RuntimeComponent c = RuntimeCatalog.load().forPlatform("llm", RuntimeCatalog.platformId(), false);
            Path fromStore = resolver.findBinary(c);
            if (fromStore != null) return fromStore;
        }
        return null;
    }

    @Override public boolean available() { return binary() != null; }

    @Override public String reason() {
        if (!lastError.isEmpty()) return lastError;
        if (binary() == null) {
            return com.ryxo.ai.core.I18n.t("engine.runtimeMissing");
        }
        return "";
    }

    @Override public String mechanism() {
        Path b = binary();
        return "llama.cpp llama-server" + (b == null ? " (not installed)" : " at " + b);
    }

    @Override public boolean loaded() { return server != null && server.isAlive() && loadedSpec != null; }

    @Override
    public void load(ModelSpec spec, GenParams params) throws Exception {
        if (loaded() && loadedSpec != null && loadedSpec.id.equals(spec.id)) return;
        unload();
        Path bin = binary();
        if (bin == null) throw new IOException(reason());
        Path model = firstModelFile(spec);
        if (model == null) throw new IOException("the model files are not on disk yet");
        port = freePort();
        List<String> cmd = new ArrayList<String>();
        cmd.add(bin.toString());
        cmd.add("-m");
        cmd.add(model.toString());
        // A vision engine is two files: the weights above and the multimodal projector. llama.cpp reads images only
        // when the projector is passed with --mmproj, so an engine that declares one and cannot find it on disk is an
        // error here rather than a silent text-only run that ignores the picture.
        if (!spec.mmprojName.isEmpty()) {
            Path projector = namedFile(spec, spec.mmprojName);
            if (projector == null) throw new IOException("the multimodal projector is not on disk yet: " + spec.mmprojName);
            cmd.add("--mmproj");
            cmd.add(projector.toString());
        }
        cmd.add("-c");
        cmd.add(Integer.toString(params.contextTokens));
        // Zero means "decide for me" in the settings, and letting llama.cpp decide gave one thread on a two-core
        // machine. A small engine on one thread is slow enough to look broken, so the thread count is set here.
        int threads = params.threads > 0 ? params.threads
                : Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
        cmd.add("-t");
        cmd.add(Integer.toString(threads));
        if (params.gpuLayers > 0) {
            cmd.add("-ngl");
            cmd.add(Integer.toString(params.gpuLayers));
        }
        cmd.add("--host");
        cmd.add("127.0.0.1");
        cmd.add("--port");
        cmd.add(Integer.toString(port));
        cmd.add("--no-warmup");
        ProcessBuilder pb = new ProcessBuilder(cmd);
        // the release archives ship their shared libraries next to the binary
        Path binDir = bin.toAbsolutePath().getParent();
        if (binDir != null) {
            String key = System.getProperty("os.name", "").toLowerCase().contains("win") ? "PATH" : "LD_LIBRARY_PATH";
            String existing = pb.environment().get(key);
            pb.environment().put(key, binDir.toString() + (existing == null || existing.isEmpty() ? "" : ":" + existing));
            pb.directory(binDir.toFile());
        }
        pb.redirectErrorStream(true);
        Path logFile = Files.createTempFile("ryxo-llama-", ".log");
        pb.redirectOutput(ProcessBuilder.Redirect.to(logFile.toFile()));
        Log.info("engine", "starting " + String.join(" ", cmd));
        server = pb.start();
        loadedSpec = spec;
        long deadline = System.currentTimeMillis() + 180_000;
        while (System.currentTimeMillis() < deadline) {
            if (!server.isAlive()) {
                String tail = tail(logFile, 2000);
                lastError = "llama-server exited before it was ready: " + tail;
                unload();
                throw new IOException(lastError);
            }
            if (health()) return;
            Thread.sleep(300);
        }
        lastError = "llama-server did not become ready within 180 seconds";
        unload();
        throw new IOException(lastError);
    }

    /** The path of one named file of a model, through the store when it is there and the models folder otherwise. */
    private Path namedFile(ModelSpec spec, String name) {
        if (name == null || name.isEmpty()) return null;
        for (ModelFile f : spec.files) {
            if (!f.name.equals(name)) continue;
            if (models != null) {
                Path throughStore = models.filePath(spec, f);
                if (throughStore != null && Files.exists(throughStore)) return throughStore;
            }
            Path p = com.ryxo.ai.core.AppPaths.models().resolve(spec.id).resolve(f.name);
            return Files.exists(p) ? p : null;
        }
        return null;
    }

    private Path firstModelFile(ModelSpec spec) {
        if (spec.files.isEmpty()) return null;
        ModelFile f = spec.files.get(0);
        if (models != null) {
            Path throughStore = models.filePath(spec, f);
            if (throughStore != null && Files.exists(throughStore)) return throughStore;
        }
        Path p = com.ryxo.ai.core.AppPaths.models().resolve(spec.id).resolve(f.name);
        return Files.exists(p) ? p : null;
    }

    private boolean health() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/health").openConnection();
            c.setConnectTimeout(1000);
            c.setReadTimeout(1000);
            int code = c.getResponseCode();
            if (code != 200) return false;
            String body = new String(c.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return body.contains("ok");
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public void unload() {
        Process p = server;
        server = null;
        loadedSpec = null;
        if (p != null) {
            p.destroy();
            try {
                if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public void cancel() {
        cancelled.set(true);
        HttpURLConnection c = activeConnection;
        if (c != null) {
            try { c.disconnect(); } catch (RuntimeException ignored) { }
        }
    }

    @Override
    public void generate(List<ChatMessage> messages, GenParams params, TokenListener listener) {
        cancelled.set(false);
        if (!loaded()) {
            listener.onError(reason());
            return;
        }
        HttpURLConnection conn = null;
        try {
            List<Object> msgs = new ArrayList<Object>();
            for (ChatMessage m : messages) {
                if (!m.hasImage()) {
                    msgs.add(Json.map("role", m.role, "content", m.content));
                    continue;
                }
                // The OpenAI shape llama-server expects for a picture: a content array of parts, the image given as a
                // local file path, which is what it accepts without a base64 round trip.
                List<Object> parts = new ArrayList<Object>();
                parts.add(Json.map("type", "text", "text", m.content));
                parts.add(Json.map("type", "image_url", "image_url", Json.map("url", m.imagePath)));
                msgs.add(Json.map("role", m.role, "content", parts));
            }
            Map<String, Object> body = Json.map(
                    "model", "local",
                    "messages", msgs,
                    "stream", Boolean.TRUE,
                    "max_tokens", params.maxTokens,
                    "temperature", params.temperature,
                    // A guard against the small model settling into a loop. It does not fix a bad prompt on its own;
                    // with the persona below it keeps a long answer from repeating one word to the token limit.
                    "repeat_penalty", 1.1,
                    "top_p", 0.9);
            byte[] payload = Json.write(body).getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/v1/chat/completions").openConnection();
            activeConnection = conn;
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(600000);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload);
            }
            int code = conn.getResponseCode();
            if (code != 200) {
                InputStream err = conn.getErrorStream();
                String text = err == null ? "" : new String(err.readAllBytes(), StandardCharsets.UTF_8);
                listener.onError("the local server answered HTTP " + code + ": " + text.trim());
                return;
            }
            StringBuilder full = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (cancelled.get()) break;
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if (data.isEmpty()) continue;
                    if ("[DONE]".equals(data)) break;
                    try {
                        Map<String, Object> chunk = Json.parseObject(data);
                        List<Object> choices = Json.arr(chunk.get("choices"));
                        if (choices.isEmpty()) continue;
                        Map<String, Object> choice = Json.obj(choices.get(0));
                        Map<String, Object> delta = Json.obj(choice.get("delta"));
                        String piece = Json.str(delta.get("content"), "");
                        if (!piece.isEmpty()) {
                            full.append(piece);
                            listener.onToken(piece);
                        }
                    } catch (RuntimeException e) {
                        Log.warn("engine", "unreadable stream chunk: " + e.getMessage());
                    }
                }
            }
            if (cancelled.get()) {
                listener.onDone(full.toString());
            } else {
                listener.onDone(full.toString());
            }
        } catch (IOException e) {
            if (cancelled.get()) listener.onDone("");
            else listener.onError("the local model stopped responding: " + e.getMessage());
        } finally {
            activeConnection = null;
            if (conn != null) conn.disconnect();
        }
    }

    private static int freePort() throws IOException {
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    private static String tail(Path file, int max) {
        try {
            String all = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            return all.length() <= max ? all : all.substring(all.length() - max);
        } catch (IOException e) {
            return "(no output captured)";
        }
    }
}
