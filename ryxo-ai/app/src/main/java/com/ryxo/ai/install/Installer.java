package com.ryxo.ai.install;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.crypto.ComponentCipher;
import com.ryxo.ai.crypto.ComponentVault;
import com.ryxo.ai.crypto.InstallKey;
import com.ryxo.ai.models.Downloader;
import com.ryxo.ai.models.ModelFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Walks an install plan and puts the components on disk.
 *
 * Each step is fetched, checked against the publisher's size and SHA-256, encrypted with the installation key and only
 * then recorded as installed. A step that fails leaves nothing behind: no half file, no state entry. Re-running skips
 * everything already installed and verified, so an interrupted install is simply run again.
 */
public final class Installer {

    public interface Listener {
        void onStep(InstallPlan.Step step, String phase, double fraction);
    }

    public static final class Result {
        public final boolean ok;
        public final boolean cancelled;
        public final String error;
        public final List<String> installed = new ArrayList<String>();
        public final List<String> skipped = new ArrayList<String>();
        public final List<String> failed = new ArrayList<String>();
        public final List<String> declined = new ArrayList<String>();

        Result(boolean ok, boolean cancelled, String error) {
            this.ok = ok;
            this.cancelled = cancelled;
            this.error = error;
        }

        public String summary() {
            return installed.size() + " installed, " + skipped.size() + " already there, " + declined.size()
                    + " declined, " + failed.size() + " failed";
        }
    }

    private final InstallPlan plan;
    private final Path dataDir;
    private final Path stateFile;
    private final Map<String, Object> state;

    public Installer(InstallPlan plan, Path dataDir) {
        this.plan = plan;
        this.dataDir = dataDir;
        this.stateFile = dataDir.resolve("install-state.json");
        this.state = loadState(stateFile);
    }

    public InstallPlan plan() { return plan; }

    public Path dataDir() { return dataDir; }

    public Path stateFile() { return stateFile; }

    public Path encryptedPath(InstallPlan.Step step) {
        Path plain = dataDir.resolve(step.dest);
        return plain.resolveSibling(plain.getFileName().toString() + ".ryxo");
    }

    /** True when this exact file was installed before and its encrypted copy is still where we left it. */
    public boolean isInstalled(InstallPlan.Step step) {
        Map<String, Object> rec = record(step.id);
        if (rec == null) return false;
        if (!step.sha256.equals(Json.str(rec.get("sha256"), ""))) return false;
        return Files.isRegularFile(encryptedPath(step));
    }

    public long installedBytes() {
        long t = 0;
        for (Map.Entry<String, Object> e : records().entrySet()) t += Json.lng(Json.obj(e.getValue()).get("bytes"), 0);
        return t;
    }

    /** Install everything in the plan except the components the user declined. */
    public Result run(Set<String> declinedComponents, Downloader.Progress progress, Downloader.Control control,
                      Listener listener) {
        Set<String> declined = declinedComponents == null ? new LinkedHashSet<String>() : declinedComponents;
        Result result = new Result(true, false, null);
        try {
            Files.createDirectories(dataDir);
            InstallKey key = InstallKey.loadOrCreate();
            for (InstallPlan.Step step : plan.steps()) {
                if (declined.contains(step.component)) {
                    result.declined.add(step.id);
                    continue;
                }
                if (control != null && control.cancelled()) {
                    return new Result(false, true, "cancelled");
                }
                if (isInstalled(step)) {
                    result.skipped.add(step.id);
                    if (listener != null) listener.onStep(step, "already installed", 1.0);
                    continue;
                }
                if (!step.available) {
                    result.failed.add(step.id);
                    if (listener != null) listener.onStep(step, "not downloadable yet", 0.0);
                    continue;
                }
                if (listener != null) listener.onStep(step, "downloading", 0.0);
                Path plain = dataDir.resolve(step.dest);
                Path enc = encryptedPath(step);
                Files.deleteIfExists(enc);
                ModelFile file = new ModelFile(nameOf(plain), step.url, step.bytes, step.sha256);
                Downloader.Outcome outcome = Downloader.fetch(file, plain, control, progress);
                if (!outcome.ok) {
                    Files.deleteIfExists(plain);
                    if (outcome.cancelled || outcome.paused) {
                        return new Result(false, outcome.cancelled, outcome.paused ? "paused" : "cancelled");
                    }
                    result.failed.add(step.id);
                    Log.warn("Installer", "step failed: " + step.id + ": " + outcome.error);
                    if (listener != null) listener.onStep(step, "failed", 0.0);
                    continue;
                }
                if (listener != null) listener.onStep(step, "encrypting", 0.9);
                ComponentCipher.encrypt(plain, enc, step.id, key);
                Files.deleteIfExists(plain);
                recordInstalled(step);
                result.installed.add(step.id);
                if (listener != null) listener.onStep(step, "installed", 1.0);
            }
        } catch (IOException e) {
            Log.error("Installer", "install failed", e);
            return new Result(false, false, e.getMessage());
        }
        if (!result.failed.isEmpty()) {
            Result r = new Result(false, false, result.failed.size() + " component(s) could not be installed");
            r.installed.addAll(result.installed);
            r.skipped.addAll(result.skipped);
            r.declined.addAll(result.declined);
            r.failed.addAll(result.failed);
            return r;
        }
        return result;
    }

    /** Decrypt a component the engine asked for. */
    public Path open(InstallPlan.Step step) throws IOException {
        return ComponentVault.plaintext(step.id, encryptedPath(step));
    }

    /**
     * Check every installed component by decrypting it and comparing against its recorded hash, so a flipped byte in
     * the body is caught, not only a missing file. Returns the ids that no longer match. Costs one pass per component.
     */
    public List<String> verifyInstalled() {
        List<String> bad = new ArrayList<String>();
        InstallKey key;
        try {
            key = InstallKey.loadOrCreate();
        } catch (IOException e) {
            return new ArrayList<String>(records().keySet());
        }
        for (Map.Entry<String, Object> e : records().entrySet()) {
            Map<String, Object> rec = Json.obj(e.getValue());
            String file = Json.str(rec.get("file"), "");
            String sha = Json.str(rec.get("sha256"), "");
            if (file.isEmpty() || !Files.isRegularFile(dataDir.resolve(file))) {
                bad.add(e.getKey());
                continue;
            }
            if (!ComponentCipher.verify(dataDir.resolve(file), e.getKey(), key)) bad.add(e.getKey());
            else if (!sha.isEmpty()) {
                try {
                    if (!ComponentCipher.readHeader(dataDir.resolve(file)).plainSha256.equals(sha)) bad.add(e.getKey());
                } catch (IOException ex) {
                    bad.add(e.getKey());
                }
            }
        }
        return bad;
    }

    /** The cheap check: header present, hash recorded. Use verifyInstalled() for the real one. */
    public List<String> verifyInstalledHeaders() {
        List<String> bad = new ArrayList<String>();
        for (Map.Entry<String, Object> e : records().entrySet()) {
            Map<String, Object> rec = Json.obj(e.getValue());
            String file = Json.str(rec.get("file"), "");
            String sha = Json.str(rec.get("sha256"), "");
            if (file.isEmpty() || !Files.isRegularFile(dataDir.resolve(file))) {
                bad.add(e.getKey());
                continue;
            }
            try {
                ComponentCipher.Header h = ComponentCipher.readHeader(dataDir.resolve(file));
                if (!h.plainSha256.equals(sha)) bad.add(e.getKey());
            } catch (IOException ex) {
                bad.add(e.getKey());
            }
        }
        return bad;
    }

    private void recordInstalled(InstallPlan.Step step) throws IOException {
        Map<String, Object> rec = new LinkedHashMap<String, Object>();
        rec.put("sha256", step.sha256);
        rec.put("bytes", step.bytes);
        rec.put("component", step.component);
        rec.put("file", step.dest + ".ryxo");
        rec.put("installed", Util.nowIso());
        records().put(step.id, rec);
        saveState();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> records() {
        Object c = state.get("components");
        if (!(c instanceof Map)) {
            Map<String, Object> fresh = new LinkedHashMap<String, Object>();
            state.put("components", fresh);
            return fresh;
        }
        return (Map<String, Object>) c;
    }

    private Map<String, Object> record(String id) {
        Object o = records().get(id);
        return o instanceof Map ? Json.obj(o) : null;
    }

    private void saveState() throws IOException {
        state.put("version", 1);
        state.put("edition", plan.edition());
        state.put("platform", plan.platform());
        state.put("updated", Util.nowIso());
        Files.createDirectories(stateFile.toAbsolutePath().getParent());
        Util.writeText(stateFile, Json.pretty(state));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> loadState(Path file) {
        Map<String, Object> empty = new LinkedHashMap<String, Object>();
        if (!Files.isRegularFile(file)) return empty;
        try {
            return Json.parseObject(Util.readText(file));
        } catch (Exception e) {
            Log.warn("Installer", "install state is unreadable, starting from nothing: " + e.getMessage());
            return empty;
        }
    }

    private static String nameOf(Path p) {
        return p.getFileName() == null ? "component.bin" : p.getFileName().toString();
    }
}
