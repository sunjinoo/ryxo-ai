package com.ryxo.ai.voice.tts;

/** One file of the speech model, with the publisher's own size and checksum. */
public final class TtsComponent {
    public final String name;
    public final String remoteName;
    public final String repo;
    public final String revision;
    public final long bytes;
    public final String sha256;
    public final boolean required;

    public TtsComponent(String name, String remoteName, String repo, String revision, long bytes, String sha256, boolean required) {
        this.name = name;
        this.remoteName = remoteName;
        this.repo = repo;
        this.revision = revision;
        this.bytes = bytes;
        this.sha256 = sha256;
        this.required = required;
    }

    public String url() {
        return "https://huggingface.co/" + repo + "/resolve/" + revision + "/" + remoteName;
    }
}
