package com.ryxo.ai.engine;

public final class GenParams {
    public final int maxTokens;
    public final double temperature;
    public final int contextTokens;
    public final int threads;
    public final int gpuLayers;

    public GenParams(int maxTokens, double temperature, int contextTokens, int threads, int gpuLayers) {
        this.maxTokens = maxTokens;
        this.temperature = temperature;
        this.contextTokens = contextTokens;
        this.threads = threads;
        this.gpuLayers = gpuLayers;
    }

    public static GenParams defaults() {
        return new GenParams(512, 0.7, 4096, 0, 0);
    }
}
