package com.ryxo.ai.models;

import com.ryxo.ai.core.EventBus;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.hw.HardwareProbe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Owns everything about model files: where they live, what state they are in, downloading, verification, activation
 * and removal. The application is fully usable with nothing installed; nothing here needs RYXO Desktop.
 */
public final class ModelManager {

    public enum State { NOT_INSTALLED, DOWNLOADING, PAUSED, VERIFYING, INSTALLED, ERROR }

    public static final class Status {
        public final String modelId;
        public final State state;
        public final long bytesOnDisk;
        public final long totalBytes;
        public final String error;
        public final boolean active;
        public final double progress;
        public final long speedBps;

        Status(String modelId, State state, long bytesOnDisk, long totalBytes, String error, boolean active,
               double progress, long speedBps) {
            this.modelId = modelId;
            this.state = state;
            this.bytesOnDisk = bytesOnDisk;
            this.totalBytes = totalBytes;
            this.error = error;
            this.active = active;
            this.progress = progress;
            this.speedBps = speedBps;
        }

        public String percentLabel() {
            if (totalBytes <= 0) return "";
            return Math.round(progress * 100) + "%";
        }
    }

    private final ModelCatalog catalog;
    private final Path modelsDir;
    private final Path stateFile;
    private final Map<String, Downloader.Control> controls = new ConcurrentHashMap<String, Downloader.Control>();
    /** Imported models: id -> the file the user pointed at, used in place. */
    private final Map<String, Path> imported = new ConcurrentHashMap<String, Path>();
    private final Map<String, String> errors = new ConcurrentHashMap<String, String>();
    private final Map<String, Long> speeds = new ConcurrentHashMap<String, Long>();
    private final Map<String, State> states = new ConcurrentHashMap<String, State>();
    private final List<Consumer<Status>> listeners = new ArrayList<Consumer<Status>>();
    private final ExecutorService pool = Executors.newFixedThreadPool(1, r -> {
        Thread t = new Thread(r, "ryxo-model-manager");
        t.setDaemon(true);
        return t;
    });
    private final AtomicReference<String> activeId = new AtomicReference<String>("");

    public ModelManager(ModelCatalog catalog, Path modelsDir) {
        this.catalog = catalog;
        this.modelsDir = modelsDir;
        this.stateFile = modelsDir.resolve(".state.json");
        try { Files.createDirectories(modelsDir); } catch (IOException e) { Log.error("models", "cannot create models dir", e); }
        loadState();
        loadImported();
    }

    /**
     * Where a model file can be read from, plaintext.
     *
     * installNow() leaves the file exactly as the publisher shipped it. The Setup page's installer writes it encrypted
     * instead (<name>.ryxo, Installer.java), so a model installed from the Setup page is not a file that can be handed
     * to llama.cpp - which is why the engine said "the model files are not on disk yet" over an installed model.
     *
     * This is deliberately the same shape as RuntimeManager.findBinary: use the plaintext file where it is, otherwise
     * open the encrypted copy through the vault into the cache, once, and run from that copy. Both halves of an install
     * are then reached the same way.
     */
    public Path readableFile(ModelSpec spec, ModelFile f) {
        if (spec == null || f == null) return null;
        Path direct = filePath(spec, f);
        if (direct != null && Files.isRegularFile(direct)) return direct;
        if (direct == null) return null;
        Path encrypted = direct.resolveSibling(direct.getFileName().toString() + ".ryxo");
        if (!Files.isRegularFile(encrypted)) return null;
        try {
            return com.ryxo.ai.crypto.ComponentVault.plaintext(
                    com.ryxo.ai.install.InstallPlan.modelComponentId(f), encrypted, suffixOf(f.name));
        } catch (Exception e) {
            Log.error("models", "cannot open the encrypted model " + f.name, e);
            return null;
        }
    }

    /**
     * Takes a GGUF file the user pointed at, reads it, and puts it in the catalogue as a model that can be loaded.
     *
     * This is the "a model is a plug" path: nothing here checks the file against a list of approved models. What is
     * read is what the file says about itself - architecture, layer count, context length - plus its size and hash, and
     * the engine is then asked to load it like any other. A file that is not a GGUF is refused before anything is
     * written, and a second import of the same path replaces the first entry rather than adding another.
     */
    public ModelSpec importFile(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) throw new IOException("no such file: " + file);
        String fileName = file.getFileName().toString();
        if (!fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".gguf")) {
            throw new IOException("this is not a .gguf file: " + fileName);
        }
        GgufReader.Meta meta = GgufReader.read(file);
        if (meta == null || meta.version < 2) throw new IOException("this file is not a GGUF this build can read");
        // A model too big for one file ships as shards: -00001-of-00003.gguf and its siblings. Picking any one of
        // them has to bring the set, or llama.cpp would be handed a first shard with the rest missing.
        java.util.List<Path> parts = shardsOf(file);
        long bytes = 0;
        for (Path part : parts) bytes += Files.size(part);
        String id = "imported-" + Util.safeName(fileName.replaceAll("(?i)\\.gguf$", ""));
        String quant = "";
        java.util.regex.Matcher q = java.util.regex.Pattern
                .compile("(?i)(q[2-8]_[kms0]|q[2-8]_[01]|f16|bf16|f32)").matcher(fileName);
        if (q.find()) quant = q.group(1).toUpperCase(java.util.Locale.ROOT);
        String shown = meta.name() == null || meta.name().isEmpty() ? fileName : meta.name();
        java.util.List<ModelFile> files = new java.util.ArrayList<ModelFile>();
        for (Path part : parts) {
            files.add(new ModelFile(part.getFileName().toString(), "", Files.size(part), Util.sha256(part)));
        }
        ModelSpec spec = new ModelSpec(id, "custom", shown, quant, "", "", meta.license(), "", "the file itself",
                files, bytes, meta.contextLength() > 0 ? (int) Math.min(32768, meta.contextLength()) : 4096,
                java.util.List.of(), parts.size() > 1, false, "", "read from " + file.toAbsolutePath(), "");
        catalog.add(spec);
        imported.put(id, file.toAbsolutePath());
        saveImported();
        Log.info("models", "imported " + fileName + " as " + id + " (" + bytes + " bytes, " + meta.architecture() + ")");
        return spec;
    }

    /** The whole shard set a picked file belongs to, in shard order; just the file itself when it is not sharded. */
    private static java.util.List<Path> shardsOf(Path file) throws IOException {
        java.util.List<Path> one = new java.util.ArrayList<Path>();
        one.add(file);
        String name = file.getFileName().toString();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(.*)-(\\d{5})-of-(\\d{5})\\.gguf$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(name);
        if (!m.matches()) return one;
        String prefix = m.group(1);
        int total = Integer.parseInt(m.group(3));
        Path dir = file.toAbsolutePath().getParent();
        java.util.List<Path> all = new java.util.ArrayList<Path>();
        for (int i = 1; i <= total; i++) {
            Path p = dir.resolve(prefix + String.format("-%05d-of-%05d.gguf", i, total));
            if (!Files.isRegularFile(p)) throw new IOException("shard " + i + " of " + total + " is missing beside " + name);
            all.add(p);
        }
        return all;
    }

    /** Imported model id -> the file it came from, kept across restarts. */
    private void saveImported() {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Path> e : imported.entrySet()) root.put(e.getKey(), e.getValue().toString());
        try {
            Files.writeString(modelsDir.resolve(".imported.json"), Json.write(root), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) {
            Log.warn("models", "cannot record imported models: " + e.getMessage());
        }
    }

    private void loadImported() {
        Path f = modelsDir.resolve(".imported.json");
        if (!Files.isRegularFile(f)) return;
        try {
            Map<String, Object> root = Json.parseObject(Files.readString(f, java.nio.charset.StandardCharsets.UTF_8));
            for (Map.Entry<String, Object> e : root.entrySet()) imported.put(e.getKey(), Path.of(String.valueOf(e.getValue())));
        } catch (Exception e) {
            Log.warn("models", "cannot read the imported model list: " + e.getMessage());
        }
    }

    /** The suffix the decrypted copy keeps, so llama.cpp and the archive tools still see what the file is. */
    private static String suffixOf(String name) {
        int dot = name == null ? -1 : name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot) : ".bin";
    }

    public ModelCatalog catalog() { return catalog; }
    public Path modelsDir() { return modelsDir; }

    public Path dir(ModelSpec spec) { return modelsDir.resolve(spec.id); }

    /**
     * Where the engine file can be read. A component installed by the installer sits encrypted next to this path, so
     * it is opened through the vault and decrypted into the cache on first use; a file downloaded the old way is used
     * exactly as it is. Nothing here decides what is installed: the bytes on disk do.
     */
    public Path filePath(ModelSpec spec, ModelFile f) {
        // A model the user imported is used where it lies: a 20 GB file must not be copied to be opened.
        Path importedHere = imported.get(spec.id);
        if (importedHere != null) {
            // A sharded import keeps its shards beside the one that was picked; find this file's own shard.
            Path beside = importedHere.resolveSibling(f.name);
            if (Files.isRegularFile(beside)) return beside;
            if (Files.isRegularFile(importedHere)) return importedHere;
        }
        Path plain = dir(spec).resolve(f.name);
        if (Files.exists(plain)) return plain;
        Path encrypted = plain.resolveSibling(f.name + ".ryxo");
        if (Files.isRegularFile(encrypted)) {
            try {
                return com.ryxo.ai.crypto.ComponentVault.plaintext("engine:" + f.name, encrypted);
            } catch (java.io.IOException e) {
                Log.warn("models", "cannot open the encrypted engine file " + f.name + ": " + e.getMessage());
            }
        }
        return plain;
    }

    public void addListener(Consumer<Status> c) { listeners.add(c); }

    private void loadState() {
        if (!Files.exists(stateFile)) return;
        try {
            Map<String, Object> root = Json.parseObject(Util.readText(stateFile));
            activeId.set(Json.str(root.get("active"), ""));
            Map<String, Object> models = Json.obj(root.get("models"));
            for (Map.Entry<String, Object> e : models.entrySet()) {
                Map<String, Object> m = Json.obj(e.getValue());
                State s = State.valueOf(Json.str(m.get("state"), "NOT_INSTALLED"));
                states.put(e.getKey(), s);
                String err = Json.str(m.get("error"), "");
                if (!err.isEmpty()) errors.put(e.getKey(), err);
            }
        } catch (Exception e) {
            Log.warn("models", "state file unreadable: " + e.getMessage());
        }
    }

    private synchronized void saveState() {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("active", activeId.get());
        Map<String, Object> models = new LinkedHashMap<String, Object>();
        for (ModelSpec s : catalog.all()) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("state", stateOf(s).name());
            String err = errors.get(s.id);
            if (err != null) m.put("error", err);
            models.put(s.id, m);
        }
        root.put("models", models);
        try {
            Util.writeText(stateFile, Json.pretty(root));
        } catch (IOException e) {
            Log.warn("models", "cannot save state: " + e.getMessage());
        }
    }

    private State stateOf(ModelSpec spec) {
        State recorded = states.get(spec.id);
        boolean complete = allFilesPresent(spec);
        boolean partial = anyPartial(spec);
        if (recorded == State.DOWNLOADING) return controls.containsKey(spec.id) ? State.DOWNLOADING : State.PAUSED;
        if (recorded == State.VERIFYING) return State.VERIFYING;
        if (recorded == State.ERROR && !complete) return State.ERROR;
        if (complete) return State.INSTALLED;
        if (partial) return State.PAUSED;
        return State.NOT_INSTALLED;
    }

    public boolean allFilesPresent(ModelSpec spec) {
        for (ModelFile f : spec.files) {
            Path p = filePath(spec, f);
            try {
                if (!Files.exists(p)) return false;
                if (f.bytes > 0 && Files.size(p) != f.bytes) return false;
            } catch (IOException e) {
                return false;
            }
        }
        return true;
    }

    private boolean anyPartial(ModelSpec spec) {
        for (ModelFile f : spec.files) {
            if (Files.exists(filePath(spec, f).resolveSibling(f.name + ".part"))) return true;
        }
        return false;
    }

    public long bytesOnDisk(ModelSpec spec) {
        long total = 0;
        for (ModelFile f : spec.files) {
            Path p = filePath(spec, f);
            try {
                if (Files.exists(p)) total += Files.size(p);
                Path part = p.resolveSibling(f.name + ".part");
                if (Files.exists(part)) total += Files.size(part);
            } catch (IOException ignored) { }
        }
        return total;
    }

    public Status status(ModelSpec spec) {
        State s = stateOf(spec);
        long bytes = bytesOnDisk(spec);
        double progress = spec.totalBytes > 0 ? Math.min(1.0, (double) bytes / spec.totalBytes) : 0;
        Long speed = speeds.get(spec.id);
        return new Status(spec.id, s, bytes, spec.totalBytes, errors.get(spec.id),
                spec.id.equals(activeId.get()), progress, speed == null ? 0 : speed);
    }

    public List<Status> allStatuses() {
        List<Status> out = new ArrayList<Status>();
        for (ModelSpec s : catalog.all()) out.add(status(s));
        return out;
    }

    public String activeId() { return activeId.get(); }

    public ModelSpec activeSpec() { return catalog.byId(activeId.get()); }

    public long installedBytes() {
        long total = 0;
        for (ModelSpec s : catalog.all()) total += bytesOnDisk(s);
        return total;
    }

    public boolean isBusy(String modelId) { return controls.containsKey(modelId); }

    /** Blocking install used by the interface worker and by the self-test. */
    public boolean installNow(ModelSpec spec, Downloader.Progress cb) {
        if (isBusy(spec.id)) return false;
        Downloader.Control ctl = new Downloader.Control();
        controls.put(spec.id, ctl);
        errors.remove(spec.id);
        states.put(spec.id, State.DOWNLOADING);
        saveState();
        publish(spec);
        boolean ok = true;
        try {
            for (ModelFile f : spec.files) {
                Path dest = filePath(spec, f);
                if (Files.exists(dest) && f.bytes > 0 && Files.size(dest) == f.bytes) {
                    continue;
                }
                Downloader.Outcome out = Downloader.fetch(f, dest, ctl, (name, done, total, speed) -> {
                    speeds.put(spec.id, speed);
                    publish(spec);
                    if (cb != null) cb.update(name, done, total, speed);
                });
                if (out.cancelled) {
                    ok = false;
                    errors.put(spec.id, "cancelled");
                    break;
                }
                if (out.paused) {
                    ok = false;
                    states.put(spec.id, State.PAUSED);
                    break;
                }
                if (!out.ok) {
                    ok = false;
                    errors.put(spec.id, out.error);
                    states.put(spec.id, State.ERROR);
                    Log.error("models", spec.name + " download failed: " + out.error, null);
                    break;
                }
            }
            if (ok) {
                states.put(spec.id, State.VERIFYING);
                publish(spec);
                ok = verifyNow(spec, null);
            }
        } catch (Exception e) {
            ok = false;
            errors.put(spec.id, e.getMessage() == null ? e.toString() : e.getMessage());
            states.put(spec.id, State.ERROR);
            Log.error("models", "install failed for " + spec.name, e);
        } finally {
            controls.remove(spec.id);
            speeds.remove(spec.id);
            if (ok) {
                states.put(spec.id, State.INSTALLED);
                errors.remove(spec.id);
                // A model that was just installed and nothing else active becomes the model in use. The alternative is
                // what happened on Windows: the model installed, the person pressed "Use this engine", the press was
                // recorded nowhere, and the app went on saying no model was active.
                if (activeId.get().isEmpty()) {
                    Log.info("models", "nothing was active, so the model just installed is now the one in use");
                    activate(spec);
                }
            } else if (states.get(spec.id) == State.DOWNLOADING) {
                states.put(spec.id, State.ERROR);
            }
            saveState();
            publish(spec);
        }
        return ok;
    }

    public void startInstall(ModelSpec spec, Downloader.Progress cb) {
        pool.submit(() -> installNow(spec, cb));
    }

    public void pause(ModelSpec spec) {
        Downloader.Control c = controls.get(spec.id);
        if (c != null) c.pause();
    }

    public void cancel(ModelSpec spec) {
        Downloader.Control c = controls.get(spec.id);
        if (c != null) c.cancel();
    }

    public boolean verifyNow(ModelSpec spec, Downloader.Progress cb) {
        states.put(spec.id, State.VERIFYING);
        publish(spec);
        boolean ok = true;
        for (ModelFile f : spec.files) {
            Path p = filePath(spec, f);
            if (!Files.exists(p)) {
                ok = false;
                errors.put(spec.id, "missing file " + f.name);
                break;
            }
            try {
                String actual = Downloader.hashWithProgress(p, cb);
                if (!actual.equalsIgnoreCase(f.sha256)) {
                    ok = false;
                    errors.put(spec.id, "checksum mismatch in " + f.name);
                    break;
                }
            } catch (IOException e) {
                ok = false;
                errors.put(spec.id, "cannot read " + f.name + ": " + e.getMessage());
                break;
            }
        }
        states.put(spec.id, ok ? State.INSTALLED : State.ERROR);
        if (ok) errors.remove(spec.id);
        saveState();
        publish(spec);
        return ok;
    }

    public void activate(ModelSpec spec) {
        if (!allFilesPresent(spec)) {
            // A press that records nothing must never be silent: the reason goes to the log and to the card.
            errors.put(spec.id, "cannot activate a model that is not installed");
            Log.warn("models", "activation refused for " + spec.id + ": its files are missing or not the size the "
                    + "publisher recorded");
            publish(spec);
            return;
        }
        activeId.set(spec.id);
        saveState();
        Log.info("models", "active model: " + spec.id + " (" + spec.name + "), written to " + stateFile);
        for (ModelSpec s : catalog.all()) publish(s);
    }

    /**
     * When nothing is active but an engine is installed, use it. A user who has just installed an edition should not
     * then be told there is no model: the installed engine is the one they agreed to.
     */
    public boolean autoSelectIfNone(String preferredLevel) {
        if (!activeId.get().isEmpty()) {
            ModelSpec current = catalog.byId(activeId.get());
            if (current != null && allFilesPresent(current)) return false;
        }
        ModelSpec preferred = preferredLevel == null || preferredLevel.isEmpty() ? null : catalog.byLevel(preferredLevel);
        if (preferred != null && allFilesPresent(preferred)) {
            activate(preferred);
            return true;
        }
        for (ModelSpec s : catalog.all()) {
            if (allFilesPresent(s)) {
                activate(s);
                return true;
            }
        }
        return false;
    }

    public void deactivate() {
        activeId.set("");
        saveState();
        for (ModelSpec s : catalog.all()) publish(s);
    }

    public void delete(ModelSpec spec) {
        if (spec.id.equals(activeId.get())) deactivate();
        try {
            Util.deleteTree(dir(spec));
        } catch (IOException e) {
            Log.warn("models", "cannot delete " + spec.name + ": " + e.getMessage());
            errors.put(spec.id, "cannot delete files: " + e.getMessage());
        }
        states.put(spec.id, State.NOT_INSTALLED);
        errors.remove(spec.id);
        saveState();
        publish(spec);
    }

    /** GGUF metadata of an installed model, or null when the files are not there yet. */
    public GgufReader.Meta metadata(ModelSpec spec) {
        for (ModelFile f : spec.files) {
            Path p = filePath(spec, f);
            if (Files.exists(p)) {
                try {
                    return GgufReader.read(p);
                } catch (IOException e) {
                    Log.warn("models", "cannot read GGUF metadata of " + f.name + ": " + e.getMessage());
                    return null;
                }
            }
        }
        return null;
    }

    public ModelRequirements.Assessment assess(ModelSpec spec, int contextTokens, HardwareProbe.Info hw) {
        Long kv = null;
        GgufReader.Meta meta = metadata(spec);
        if (meta != null && meta.kvBytesPerToken() > 0) kv = meta.kvBytesPerToken();
        return ModelRequirements.assess(spec, contextTokens, hw, kv);
    }

    /** Compares the recorded size with what the server currently serves. Never changes any file. */
    public String checkUpdate(ModelSpec spec) {
        for (ModelFile f : spec.files) {
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(f.url).openConnection();
                c.setRequestMethod("HEAD");
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", "RYXO-AI/1.0");
                int code = c.getResponseCode();
                long len = c.getContentLengthLong();
                if (code >= 200 && code < 400 && len > 0 && f.bytes > 0 && len != f.bytes) {
                    return "upstream file size changed (" + len + " bytes now, catalog records " + f.bytes + ")";
                }
            } catch (IOException e) {
                return "could not reach the model host: " + e.getMessage();
            }
        }
        return "";
    }

    private void publish(ModelSpec spec) {
        Status st = status(spec);
        for (Consumer<Status> l : new ArrayList<Consumer<Status>>(listeners)) {
            try { l.accept(st); } catch (RuntimeException e) { Log.warn("models", "listener failed: " + e); }
        }
        EventBus.publish(EventBus.MODEL_STATE, st);
    }

    public void shutdown() { pool.shutdownNow(); }
}
