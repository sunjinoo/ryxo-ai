package com.ryxo.ai.ui;

/**
 * Starts the interface. A plain class that does not extend Application, so the app can be launched from a
 * class path without the JavaFX module path.
 */
public final class Launcher {

    private Launcher() { }

    public static void main(String[] args) {
        javafx.application.Application.launch(Main.class, args);
    }
}
