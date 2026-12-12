package com.ryxo.ai.voice.tts;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.models.Downloader;
import com.ryxo.ai.models.ModelFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Keeps the speech model as an optional, verified component. Nothing is downloaded without the user asking. */
public final class NamaaModelManager {

    private final TtsModelManifest manifest;
    private final Path modelsRoot;
    /** Why the last download refused, in words the page can show. */
    private volatile String lastError = "";

    public String lastError() { return lastError; }

    public NamaaModelManager(TtsModelManifest manifest, Path modelsRoot) {
        this.manifest = manifest;
        this.modelsRoot = modelsRoot;
    }

    public TtsModelManifest manifest() { return manifest; }

    /**
     * Whether the Egyptian engine can run on this platform at all.
     *
     * Its parts are a Linux CPython and a Linux torch, so on any other platform the download would be 292.8 MB of
     * files that cannot run. The setup plan was gated first; this is the same gate for the Voice page's own button,
     * which goes down a different road to the same files.
     */
    public static boolean supportedOn(String platform) {
        return platform != null && platform.startsWith("linux");
    }

    public boolean supportedHere() {
        return supportedOn(com.ryxo.ai.engine.RuntimeCatalog.platformId());
    }

    public Path folder() { return modelsRoot.resolve(manifest.id); }

    public boolean installed() { return verify().isEmpty(); }

    public List<String> verify() {
        List<String> problems = new ArrayList<String>();
        Path dir = folder();
        if (!Files.isDirectory(dir)) {
            problems.add(I18n.t("voice.problem.notDownloaded"));
            return problems;
        }
        for (TtsComponent c : manifest.components) {
            Path f = dir.resolve(c.name);
            if (!Files.isRegularFile(f)) {
                if (c.required) problems.add(I18n.t("voice.problem.missing", "name", c.name));
                continue;
            }
            try {
                long size = Files.size(f);
                if (c.bytes > 0 && size != c.bytes) {
                    if (c.required) problems.add(I18n.t("voice.problem.size", "name", c.name,
                            "size", String.valueOf(size), "published", String.valueOf(c.bytes)));
                    continue;
                }
                if (c.sha256 != null && !c.sha256.isEmpty() && !c.sha256.equalsIgnoreCase(Util.sha256(f))) {
                    if (c.required) problems.add(I18n.t("voice.problem.checksum", "name", c.name));
                }
            } catch (IOException e) {
                if (c.required) problems.add(I18n.t("voice.problem.unreadable", "name", c.name,
                            "error", String.valueOf(e.getMessage())));
            }
        }
        return problems;
    }

    public String state() {
        List<String> problems = verify();
        if (problems.isEmpty()) {
            return manifest.name + " is installed and every file matches its published checksum ("
                    + Util.humanBytes(manifest.totalBytes()) + ").";
        }
        return manifest.name + ": " + String.join("; ", problems) + ".";
    }

    public boolean download(Downloader.Progress cb) {
        if (!supportedHere()) {
            lastError = I18n.t("voice.problem.platform", "platform", com.ryxo.ai.engine.RuntimeCatalog.platformId());
            Log.info("tts", "the Egyptian voice was not downloaded: no build for "
                    + com.ryxo.ai.engine.RuntimeCatalog.platformId());
            return false;
        }
        try {
            Files.createDirectories(folder());
            for (TtsComponent c : manifest.components) {
                Path dest = folder().resolve(c.name);
                if (Files.exists(dest) && (c.bytes == 0 || Files.size(dest) == c.bytes)) continue;
                ModelFile f = new ModelFile(c.name, c.url(), c.bytes, c.sha256);
                Downloader.Outcome out = Downloader.fetch(f, dest, new Downloader.Control(), cb);
                if (!out.ok) {
                    Log.error("tts", "cannot download " + c.name + ": " + out.error, null);
                    return false;
                }
            }
            return installed();
        } catch (IOException e) {
            Log.error("tts", "speech model download failed", e);
            return false;
        }
    }

    public void remove() {
        try {
            Util.deleteTree(folder());
        } catch (IOException e) {
            Log.warn("tts", "cannot remove the speech model: " + e.getMessage());
        }
    }

    /** A small marker so the page can show what is installed without hashing 3 GB every time it is opened. */
    public void writeMarker() {
        try {
            Util.writeText(folder().resolve(".installed.json"),
                    Json.pretty(Json.map("id", manifest.id, "at", Util.nowIso(),
                            "bytes", manifest.totalBytes(), "license", manifest.license)));
        } catch (IOException ignored) { }
    }
}
