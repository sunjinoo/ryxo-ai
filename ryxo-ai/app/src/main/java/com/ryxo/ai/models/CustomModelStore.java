package com.ryxo.ai.models;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Models the owner imports from their own disk.
 *
 * An import is a real catalogue entry, built here and stored in the models folder next to the downloaded ones, so
 * everything downstream treats it like any other engine: the same file checks, the same verification, the same
 * activation. Two things differ by design. Its files are copied into the models folder rather than downloaded, and its
 * hash is computed from the file that was actually imported, because there is no publisher to compare against.
 *
 * A projector (mmproj) is optional. With one the model reads images, without one it does not, which is exactly what
 * llama.cpp does with the same two files.
 */
public final class CustomModelStore {

    public static final String LEVEL = "custom";

    private final Path modelsDir;
    private final Path index;

    public CustomModelStore(Path modelsDir) {
        this.modelsDir = modelsDir;
        this.index = modelsDir.resolve("custom-models.json");
    }

    /** Every imported model, newest last. A broken or missing index means none, never an exception at startup. */
    public List<ModelSpec> load() {
        List<ModelSpec> out = new ArrayList<ModelSpec>();
        if (!Files.exists(index)) return out;
        try {
            Map<String, Object> root = Json.parseObject(new String(Files.readAllBytes(index), StandardCharsets.UTF_8));
            for (Object o : Json.arr(root.get("models"))) {
                ModelSpec s = ModelCatalog.specFromJson(Json.obj(o));
                if (s != null && !s.id.isEmpty()) out.add(s);
            }
        } catch (Exception e) {
            Log.error("models", "cannot read custom-models.json: " + e.getMessage(), e);
        }
        return out;
    }

    /**
     * Copies a model into the models folder and records it.
     *
     * @param displayName what the owner calls it; the id is derived from this and kept unique
     * @param gguf        the weights file
     * @param mmproj      the projector, or null when the model has no image input
     */
    public ModelSpec importFiles(String displayName, Path gguf, Path mmproj) throws IOException {
        if (gguf == null || !Files.isRegularFile(gguf)) throw new IOException("no model file to import");
        if (!gguf.getFileName().toString().toLowerCase().endsWith(".gguf")) {
            throw new IOException("not a GGUF file: " + gguf.getFileName());
        }
        if (mmproj != null) {
            if (!Files.isRegularFile(mmproj)) throw new IOException("no projector file to import");
            if (!mmproj.getFileName().toString().toLowerCase().endsWith(".gguf")) {
                throw new IOException("not a GGUF projector: " + mmproj.getFileName());
            }
        }

        String shown = displayName == null || displayName.trim().isEmpty() ? derivedName(gguf) : displayName.trim();
        String base = "custom-" + slug(shown);
        String id = base;
        List<ModelSpec> existing = load();
        for (int n = 2; taken(existing, id); n++) id = base + "-" + n;

        Path dir = modelsDir.resolve(id);
        Files.createDirectories(dir);
        Path weights = dir.resolve(gguf.getFileName().toString());
        Files.copy(gguf, weights, StandardCopyOption.REPLACE_EXISTING);

        List<ModelFile> files = new ArrayList<ModelFile>();
        files.add(new ModelFile(weights.getFileName().toString(), weights.toUri().toString(),
                Files.size(weights), sha256(weights)));

        String projectorName = "";
        if (mmproj != null) {
            Path projector = dir.resolve(mmproj.getFileName().toString());
            Files.copy(mmproj, projector, StandardCopyOption.REPLACE_EXISTING);
            projectorName = projector.getFileName().toString();
            files.add(new ModelFile(projectorName, projector.toUri().toString(),
                    Files.size(projector), sha256(projector)));
        }

        long total = 0;
        for (ModelFile f : files) total += f.bytes;

        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("id", id);
        entry.put("level", LEVEL);
        entry.put("name", shown);
        entry.put("quantization", quantizationOf(gguf.getFileName().toString()));
        entry.put("repo", "imported");
        entry.put("repo_revision", "");
        entry.put("license", "owner-supplied");
        entry.put("license_url", "");
        List<Object> fileList = new ArrayList<Object>();
        for (ModelFile f : files) {
            Map<String, Object> fo = new LinkedHashMap<String, Object>();
            fo.put("name", f.name);
            fo.put("url", f.url);
            fo.put("bytes", f.bytes);
            fo.put("sha256", f.sha256);
            fileList.add(fo);
        }
        entry.put("files", fileList);
        entry.put("total_bytes", total);
        entry.put("context_tokens", 4096);
        entry.put("sharded", false);
        entry.put("image_input", mmproj != null);
        if (mmproj != null) entry.put("mmproj", projectorName);
        entry.put("recommended_for", LEVEL);
        entry.put("verified_on", "");
        entry.put("verified_against", "hash computed from the imported file");

        List<Object> all = new ArrayList<Object>();
        for (ModelSpec s : existing) all.add(s.toJson());
        all.add(entry);
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("schema", 1);
        root.put("note", "Models imported from the owner's own disk. The hash of each file is computed at import time "
                + "because there is no publisher to compare it with.");
        root.put("models", all);
        Files.write(index, Json.pretty(root).getBytes(StandardCharsets.UTF_8));
        Log.info("models", "imported " + id + " (" + Util.humanBytes(total) + ")");
        return ModelCatalog.specFromJson(entry);
    }

    /** Removes an imported model: its record first, then its folder. A missing folder is not a failure. */
    public boolean remove(String id) {
        List<ModelSpec> existing = load();
        List<Object> keep = new ArrayList<Object>();
        boolean found = false;
        for (ModelSpec s : existing) {
            if (s.id.equals(id)) found = true; else keep.add(s.toJson());
        }
        if (!found) return false;
        try {
            Map<String, Object> root = new LinkedHashMap<String, Object>();
            root.put("schema", 1);
            root.put("models", keep);
            Files.write(index, Json.pretty(root).getBytes(StandardCharsets.UTF_8));
            Path dir = modelsDir.resolve(id);
            if (Files.isDirectory(dir)) {
                try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                        try { Files.deleteIfExists(p); } catch (IOException ignored) { }
                    });
                }
            }
        } catch (IOException e) {
            Log.error("models", "cannot remove " + id + ": " + e.getMessage(), e);
            return false;
        }
        return true;
    }

    public Path indexFile() { return index; }

    static boolean taken(List<ModelSpec> existing, String id) {
        for (ModelSpec s : existing) if (s.id.equals(id)) return true;
        return false;
    }

    /** A readable id fragment: letters and digits kept, everything else folded to a single dash. */
    public static String slug(String text) {
        StringBuilder b = new StringBuilder();
        boolean dash = false;
        for (char c : text.toLowerCase().toCharArray()) {
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                b.append(c);
                dash = false;
            } else if (!dash && b.length() > 0) {
                b.append('-');
                dash = true;
            }
        }
        String s = b.toString();
        while (s.endsWith("-")) s = s.substring(0, s.length() - 1);
        if (s.length() > 48) s = s.substring(0, 48);
        return s.isEmpty() ? "model" : s;
    }

    /**
     * The name to show when the owner gave none: the file name without its extension and without the quantisation tag,
     * because the library prints the tag separately and "Model-Q4_K_M Q4_K_M" reads like a mistake.
     */
    static String derivedName(Path gguf) {
        String name = gguf.getFileName().toString().replaceAll("(?i)\\.gguf$", "");
        String quant = quantizationOf(gguf.getFileName().toString());
        if (!"GGUF".equals(quant) && name.toUpperCase().endsWith("-" + quant)) {
            name = name.substring(0, name.length() - quant.length() - 1);
        }
        return name;
    }

    /** The quantisation tag as the file name carries it, so the library shows what the owner actually has. */
    static String quantizationOf(String fileName) {
        String upper = fileName.toUpperCase();
        for (String q : new String[] {"Q8_0", "Q6_K", "Q5_K_M", "Q5_K_S", "Q4_K_M", "Q4_K_S", "Q4_0", "Q3_K_L",
                "Q3_K_M", "Q3_K_S", "Q2_K", "IQ4_XS", "IQ3_M", "IQ2_M", "F16", "BF16"}) {
            if (upper.contains(q)) return q;
        }
        return "GGUF";
    }

    static String sha256(Path file) throws IOException {
        MessageDigest md = Util.sha256Digest();
        byte[] buf = new byte[1 << 16];
        try (InputStream in = Files.newInputStream(file)) {
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        return Util.hex(md.digest());
    }
}
