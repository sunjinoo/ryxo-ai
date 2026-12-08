package com.ryxo.ai.engine;

public interface TokenListener {
    void onToken(String piece);

    void onDone(String fullText);

    void onError(String message);
}
