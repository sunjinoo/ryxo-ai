package com.ryxo.ai.voice.tts;

import java.util.ArrayList;
import java.util.List;

/**
 * The Egyptian Arabic speech model, recorded the same way RYXO Desktop records it so both products use one voice
 * stack: the NAMAA Egyptian fine-tune supplies the speech transformer and the rest of the pipeline comes from the
 * Chatterbox base repository the publisher names. Both are MIT, and every file is attributed to its own repository.
 */
public final class TtsModelManifest {

    public final String id;
    public final String name;
    public final String revision;
    public final String sourceUrl;
    public final String baseModel;
    public final String license;
    public final boolean commercialUse;
    public final String runtime;
    public final List<TtsComponent> components;
    public final List<String> openQuestions;

    public TtsModelManifest(String id, String name, String revision, String sourceUrl, String baseModel,
                            String license, boolean commercialUse, String runtime, List<TtsComponent> components,
                            List<String> openQuestions) {
        this.id = id;
        this.name = name;
        this.revision = revision;
        this.sourceUrl = sourceUrl;
        this.baseModel = baseModel;
        this.license = license;
        this.commercialUse = commercialUse;
        this.runtime = runtime;
        this.components = components;
        this.openQuestions = openQuestions;
    }

    public static TtsModelManifest namaa() {
        final String namaa = "NAMAA-Space/NAMAA-Egyptian-TTS";
        final String namaaRev = "bee585b6bc3a3180e257f57d5fd84fa14c31db83";
        final String base = "ResembleAI/chatterbox";
        final String baseRev = "5bb1f6ee58e50c3b8d408bc82a6d3740c2db6e18";
        List<TtsComponent> files = new ArrayList<TtsComponent>();
        files.add(new TtsComponent("t3_mtl23ls_v2.safetensors", "t3_mtl23ls_v2.safetensors", namaa, namaaRev,
                2143989752L, "091507e8c2b2918061879f5477f5b43b15d13a7569ac38edc32def959fedc567", true));
        files.add(new TtsComponent("s3gen.pt", "s3gen.pt", base, baseRev,
                1057165844L, "9b9ff07e60b20c136e2b1b3d7563a24604e8d2c4c267888d1ee929dd0151d2a3", true));
        files.add(new TtsComponent("ve.pt", "ve.pt", base, baseRev,
                5698626L, "4b16d836bc598509860f6fa068165a8bb5e9ac84f05582dfcf278a5a372879f1", true));
        files.add(new TtsComponent("conds.pt", "conds.pt", base, baseRev,
                107374L, "6552d70568833628ba019c6b03459e77fe71ca197d5c560cef9411bee9d87f4e", true));
        files.add(new TtsComponent("grapheme_mtl_merged_expanded_v1.json",
                "grapheme_mtl_merged_expanded_v1.json", base, baseRev, 69989L,
                "69632f47220a788a52ce2661d096453c5655e9bf25289d89a8d832c46ee07dbf", true));
        files.add(new TtsComponent("tokenizer.json", "tokenizer.json", base, baseRev, 0L, "", false));
        List<String> open = new ArrayList<String>();
        open.add("The Chatterbox multilingual pipeline needs Python with the chatterbox package. RYXO AI bundles a "
                + "pinned portable Python with the exact wheels: 1,977,803,746 bytes once unpacked, shipped as a "
                + "544,914,003-byte archive, so nothing is fetched at runtime and nothing is resolved from the user's "
                + "own Python.");
        open.add("The Egyptian checkpoint is published under the MIT licence, which allows commercial use with "
                + "attribution. The repository names no training data, so where the weights came from cannot be "
                + "verified beyond that label.");
        open.add("The voice is the model's own default speaker. No cloned or celebrity voice is used anywhere.");
        return new TtsModelManifest("namaa-egyptian-tts", "NAMAA Egyptian Arabic speech", namaaRev,
                "https://huggingface.co/" + namaa, "NAMAA-Space/NAMAA-Egyptian-TTS, a fine-tune of ResembleAI/chatterbox (MIT)", "MIT", true,
                "Python worker holding the model, called once per passage", files, open);
    }

    public long totalBytes() {
        long t = 0;
        for (TtsComponent c : components) t += c.bytes;
        return t;
    }
}
