package com.ryxo.ai.bridge;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;
import com.ryxo.ai.models.ModelFile;
import com.ryxo.ai.models.ModelSpec;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The link file RYXO Desktop reads: ryxo-ai.json.
 *
 * It exists only while RYXO AI has an engine that is installed and active. It names the engine, the folder that holds
 * its files and the runtime that serves it, so the desktop app can use this assistant instead of carrying its own.
 * When the engine is deleted or nothing is active the file is removed, so the desktop side never finds a stale link
 * that points at files that are not there.
 */
public final class AiLinkFile {

    public static final String FILE_NAME = "ryxo-ai.json";
    public static final int SCHEMA = 1;

    private AiLinkFile() { }

    public static Path fileIn(Path dir) {
        return dir.resolve(FILE_NAME);
    }

    /**
     * Writes the link file, or removes it when there is nothing complete to point at.
     * Returns true when a link file was written.
     */
    public static boolean write(Path dir, ModelSpec spec, List<Path> modelFiles, Path serverBinary) {
        Path target = fileIn(dir);
        boolean complete = spec != null && modelFiles != null && !modelFiles.isEmpty()
                && serverBinary != null && Files.exists(serverBinary);
        if (complete) {
            for (Path p : modelFiles) if (!Files.exists(p)) complete = false;
        }
        if (!complete) {
            invalidate(dir);
            return false;
        }
        Map<String, Object> engine = new LinkedHashMap<String, Object>();
        engine.put("id", spec.id);
        engine.put("name", spec.name);
        engine.put("quantization", spec.quantization);
        engine.put("license", spec.license);
        engine.put("contextTokens", spec.contextTokens);
        List<String> names = new ArrayList<String>();
        List<String> paths = new ArrayList<String>();
        for (ModelFile f : spec.files) names.add(f.name);
        for (Path p : modelFiles) paths.add(p.toAbsolutePath().toString());
        engine.put("files", names);
        engine.put("paths", paths);

        Map<String, Object> runtime = new LinkedHashMap<String, Object>();
        runtime.put("kind", "llama.cpp");
        runtime.put("server", serverBinary.toAbsolutePath().toString());

        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("schema", SCHEMA);
        root.put("product", "RYXO AI");
        root.put("assistant", "Lisa");
        root.put("engine", engine);
        root.put("runtime", runtime);
        root.put("filesDir", modelFiles.get(0).toAbsolutePath().getParent().toString());
        root.put("complete", true);
        root.put("updated", Util.nowIso());
        try {
            Files.createDirectories(dir);
            Util.writeText(target, Json.pretty(root));
            Log.info("bridge", "link file written for " + spec.id);
            return true;
        } catch (IOException e) {
            Log.warn("bridge", "could not write the link file: " + e.getMessage());
            return false;
        }
    }

    /** Removes the link file so nothing can follow a link to an engine that is gone. */
    public static void invalidate(Path dir) {
        Path target = fileIn(dir);
        try {
            if (Files.exists(target)) {
                Files.delete(target);
                Log.info("bridge", "link file removed");
            }
        } catch (IOException e) {
            Log.warn("bridge", "could not remove the link file: " + e.getMessage());
        }
    }

    /** True when a complete link file is present and every file it names exists. */
    public static boolean isComplete(Path dir) {
        Path target = fileIn(dir);
        if (!Files.exists(target)) return false;
        try {
            Map<String, Object> root = Json.parseObject(Util.readText(target));
            if (!Json.bool(root.get("complete"), false)) return false;
            Map<String, Object> engine = Json.obj(root.get("engine"));
            for (Object o : Json.strList(engine.get("paths"))) if (!Files.exists(Path.of(o.toString()))) return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
