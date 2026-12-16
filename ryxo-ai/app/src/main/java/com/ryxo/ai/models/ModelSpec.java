package com.ryxo.ai.models;

import java.util.ArrayList;
import java.util.List;

public final class ModelSpec {
    public final String id;
    public final String level;
    public final String name;
    public final String quantization;
    public final String repo;
    public final String repoRevision;
    public final String license;
    public final String licenseUrl;
    public final String languagesSource;
    public final List<ModelFile> files;
    public final long totalBytes;
    public final int contextTokens;
    public final List<String> languages;
    public final boolean sharded;
    public final boolean imageInput;
    /** The multimodal projector that goes with the weights, or empty when the model reads text only. */
    public final String mmprojName;
    public final String verifiedOn;
    public final String verifiedAgainst;
    public final String recommendedFor;

    public ModelSpec(String id, String level, String name, String quantization, String repo, String repoRevision,
                     String license, String licenseUrl, String languagesSource, List<ModelFile> files,
                     long totalBytes, int contextTokens, List<String> languages, boolean sharded,
                     boolean imageInput, String mmprojName, String verifiedOn, String verifiedAgainst,
                     String recommendedFor) {
        this.id = id;
        this.level = level;
        this.name = name;
        this.quantization = quantization;
        this.repo = repo;
        this.repoRevision = repoRevision;
        this.license = license;
        this.licenseUrl = licenseUrl;
        this.languagesSource = languagesSource;
        this.files = files;
        this.totalBytes = totalBytes;
        this.contextTokens = contextTokens;
        this.languages = languages;
        this.sha256All = new ArrayList<String>();
        for (ModelFile f : files) this.sha256All.add(f.sha256);
        this.sharded = sharded;
        this.imageInput = imageInput;
        this.mmprojName = mmprojName == null ? "" : mmprojName;
        this.verifiedOn = verifiedOn;
        this.verifiedAgainst = verifiedAgainst;
        this.recommendedFor = recommendedFor;
    }

    /** True when this engine reads images, which needs both the weights and the projector on disk. */
    public boolean readsImages() { return imageInput && !mmprojName.isEmpty(); }

    /** Hashes in file order, kept so the interface can show exactly what will be verified. */
    public final List<String> sha256All;

    public String levelLabel() {
        switch (level) {
            case "compact": return "Compact";
            case "advanced": return "Advanced";
            case "large": return "Large";
            case "custom": return "Imported";
            default: return level;
        }
    }

    /** True for a model the owner imported from their own disk rather than one the catalogue ships. */
    public boolean imported() { return "custom".equals(level); }

    /** The same shape the bundled catalogue uses, so an imported model is stored exactly like a shipped one. */
    public java.util.Map<String, Object> toJson() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("level", level);
        m.put("name", name);
        m.put("quantization", quantization);
        m.put("repo", repo);
        m.put("repo_revision", repoRevision);
        m.put("license", license);
        m.put("license_url", licenseUrl);
        java.util.List<Object> fs = new java.util.ArrayList<Object>();
        for (ModelFile f : files) {
            java.util.Map<String, Object> fo = new java.util.LinkedHashMap<String, Object>();
            fo.put("name", f.name);
            fo.put("url", f.url);
            fo.put("bytes", f.bytes);
            fo.put("sha256", f.sha256);
            fs.add(fo);
        }
        m.put("files", fs);
        m.put("total_bytes", totalBytes);
        m.put("context_tokens", contextTokens);
        m.put("languages", languages);
        m.put("languages_source", languagesSource);
        m.put("sharded", sharded);
        m.put("image_input", imageInput);
        if (!mmprojName.isEmpty()) m.put("mmproj", mmprojName);
        m.put("verified_on", verifiedOn);
        m.put("verified_against", verifiedAgainst);
        m.put("recommended_for", recommendedFor);
        return m;
    }

    public String fileNames() {
        StringBuilder sb = new StringBuilder();
        for (ModelFile f : files) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(f.name);
        }
        return sb.toString();
    }
}
