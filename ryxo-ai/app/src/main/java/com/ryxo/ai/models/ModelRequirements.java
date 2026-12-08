package com.ryxo.ai.models;

import com.ryxo.ai.core.Util;
import com.ryxo.ai.hw.HardwareProbe;

/**
 * Memory and disk needs of a model. Before a file is on disk the figure is a floor derived from the file size and is
 * labelled as an estimate; after it is on disk the KV cache is computed from the GGUF metadata itself.
 */
public final class ModelRequirements {

    public static final class Assessment {
        public final long minRamMb;
        public final long recRamMb;
        public final long kvBytesPerToken;
        public final boolean exact;
        public final String verdict;
        public final String basis;

        Assessment(long minRamMb, long recRamMb, long kvBytesPerToken, boolean exact, String verdict, String basis) {
            this.minRamMb = minRamMb;
            this.recRamMb = recRamMb;
            this.kvBytesPerToken = kvBytesPerToken;
            this.exact = exact;
            this.verdict = verdict;
            this.basis = basis;
        }

        public String minRamLabel() { return minRamMb + " MB"; }
        public String recRamLabel() { return recRamMb + " MB"; }
    }

    public static final String COMFORTABLE = "runs comfortably";
    public static final String TIGHT = "may be slow";
    public static final String INSUFFICIENT = "not enough memory";
    public static final String UNKNOWN = "cannot tell";

    private ModelRequirements() {}

    public static Assessment assess(ModelSpec spec, int contextTokens, HardwareProbe.Info hw, Long kvBytesPerToken) {
        long weightsMb = spec.totalBytes / (1024L * 1024L);
        long kvPerToken;
        boolean exact;
        if (kvBytesPerToken != null && kvBytesPerToken > 0) {
            kvPerToken = kvBytesPerToken;
            exact = true;
        } else {
            // No GGUF metadata yet: a documented floor of 25% over the weights covers the runtime and a small context.
            kvPerToken = 0;
            exact = false;
        }
        long ctx = Math.max(512, contextTokens);
        long kvMb = exact ? (kvPerToken * ctx) / (1024L * 1024L) : 0;
        long minRam = weightsMb + kvMb + (exact ? 384 : Math.max(384, weightsMb / 4));
        long recRam = weightsMb + (exact ? (kvPerToken * ctx * 2) / (1024L * 1024L) : weightsMb / 3) + 1024;

        String verdict;
        if (hw == null || hw.ramTotalMb <= 0) {
            verdict = UNKNOWN;
        } else if (hw.ramTotalMb < minRam) {
            verdict = INSUFFICIENT;
        } else if (hw.ramTotalMb < recRam) {
            verdict = TIGHT;
        } else {
            verdict = COMFORTABLE;
        }
        String basis = exact
                ? "KV cache computed from the GGUF metadata at " + ctx + " tokens, plus the file size and a 384 MB runtime allowance"
                : "estimated from the file size plus a runtime allowance; the exact KV cache is computed once the file is downloaded";
        return new Assessment(minRam, recRam, kvPerToken, exact, verdict, basis);
    }

    public static String diskLabel(ModelSpec spec) {
        return Util.humanBytes(spec.totalBytes) + " download, " + Util.humanBytes(spec.totalBytes) + " on disk";
    }
}
