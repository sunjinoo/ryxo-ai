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
    public final String verifiedOn;
    public final String verifiedAgainst;
    public final String recommendedFor;

    public ModelSpec(String id, String level, String name, String quantization, String repo, String repoRevision,
                     String license, String licenseUrl, String languagesSource, List<ModelFile> files,
                     long totalBytes, int contextTokens, List<String> languages, boolean sharded,
                     boolean imageInput, String verifiedOn, String verifiedAgainst, String recommendedFor) {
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
        this.verifiedOn = verifiedOn;
        this.verifiedAgainst = verifiedAgainst;
        this.recommendedFor = recommendedFor;
    }

    /** Hashes in file order, kept so the interface can show exactly what will be verified. */
    public final List<String> sha256All;

    public String levelLabel() {
        switch (level) {
            case "compact": return "Compact";
            case "advanced": return "Advanced";
            case "large": return "Large";
            default: return level;
        }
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
