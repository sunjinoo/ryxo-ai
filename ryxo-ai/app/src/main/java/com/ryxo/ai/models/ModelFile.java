package com.ryxo.ai.models;

/** One downloadable file of a model. Sizes and hashes come from the catalog, which records where they were read. */
public final class ModelFile {
    public final String name;
    public final String url;
    public final long bytes;
    public final String sha256;

    public ModelFile(String name, String url, long bytes, String sha256) {
        this.name = name;
        this.url = url;
        this.bytes = bytes;
        this.sha256 = sha256;
    }
}
