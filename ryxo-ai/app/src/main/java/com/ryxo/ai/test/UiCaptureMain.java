package com.ryxo.ai.test;

/** Entry point: JavaFX refuses to start when the launch class itself extends Application from the classpath. */
public final class UiCaptureMain {

    public static void main(String[] args) throws Exception {
        UiCapture.run(args);
    }
}
