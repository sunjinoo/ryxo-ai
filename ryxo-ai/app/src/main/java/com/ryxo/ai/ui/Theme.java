package com.ryxo.ai.ui;

import javafx.scene.Scene;

/** The RYXO family look: the same navy, accent and teal the desktop app uses. */
public final class Theme {

    public static final String BG = "#070b14";
    public static final String PANEL = "#0a101c";
    public static final String CARD = "#0e1626";
    public static final String CARD_HI = "#14203a";
    public static final String LINE = "#26344a";
    public static final String TEXT = "#e8eefb";
    public static final String DIM = "#8fa0bb";
    public static final String ACCENT = "#6c7bff";
    public static final String SECOND = "#35e0d0";

    private Theme() { }

    public static String css() {
        return ".root{-fx-font-family:'Segoe UI','Noto Sans Arabic',sans-serif;-fx-font-size:13px;"
                + "-fx-background-color:" + BG + ";}"
                + ".sidebar{-fx-background-color:" + PANEL + ";-fx-padding:10;}"
                + ".card{-fx-background-color:" + CARD + ";-fx-background-radius:10;-fx-padding:10;}"
                + ".bubble-user{-fx-background-color:" + CARD_HI + ";-fx-background-radius:10;-fx-padding:10;}"
                + ".bubble-lisa{-fx-background-color:" + CARD + ";-fx-background-radius:10;-fx-padding:10;}"
                + ".code{-fx-font-family:'DejaVu Sans Mono',monospace;-fx-background-color:#060a12;"
                + "-fx-text-fill:" + SECOND + ";-fx-padding:8;-fx-background-radius:8;}"
                + ".label{-fx-text-fill:" + TEXT + ";}"
                + ".dim{-fx-text-fill:" + DIM + ";}"
                + ".brand{-fx-text-fill:" + TEXT + ";-fx-font-size:16px;-fx-font-weight:bold;}"
                + ".button{-fx-background-color:" + CARD_HI + ";-fx-text-fill:" + TEXT + ";-fx-background-radius:8;}"
                + ".button:hover{-fx-background-color:" + LINE + ";}"
                + ".primary{-fx-background-color:" + ACCENT + ";-fx-text-fill:white;-fx-background-radius:8;}"
                + ".nav{-fx-background-color:transparent;-fx-text-fill:" + DIM + ";-fx-alignment:center-left;"
                + "-fx-padding:7 10 7 10;-fx-background-radius:8;}"
                + ".nav:hover{-fx-background-color:" + CARD + ";-fx-text-fill:" + TEXT + ";}"
                + ".list-view,.list-cell{-fx-background-color:transparent;-fx-text-fill:" + TEXT + ";}"
                + ".list-cell:filled:selected{-fx-background-color:" + CARD_HI + ";}"
                + ".text-field,.text-area{-fx-background-color:" + CARD + ";-fx-text-fill:" + TEXT + ";"
                + "-fx-prompt-text-fill:" + DIM + ";-fx-background-radius:8;}"
                + ".status{-fx-background-color:" + PANEL + ";-fx-padding:6 10 6 10;}"
                + ".text-area .content{-fx-background-color:" + CARD + ";-fx-background-radius:8;}"
                + ".text-area .scroll-pane,.text-area .scroll-pane .viewport{-fx-background-color:transparent;}"
                + ".list-view .scroll-bar:horizontal{-fx-opacity:0;-fx-pref-height:0;-fx-max-height:0;}"
                + ".scroll-bar{-fx-background-color:transparent;}"
                + ".scroll-bar .thumb{-fx-background-color:" + LINE + ";-fx-background-radius:4;}"
                + ".scroll-bar .increment-button,.scroll-bar .decrement-button{-fx-opacity:0;}"
                + ".scroll-bar .increment-arrow,.scroll-bar .decrement-arrow{-fx-opacity:0;}"
                + ".list-cell{-fx-padding:6 8 6 8;-fx-background-radius:8;}";
    }

    public static void apply(Scene scene) {
        scene.getRoot().getStyleClass().add("root");
        scene.getRoot().setStyle("-fx-background-color:" + BG + ";");
        try {
            java.nio.file.Path p = java.nio.file.Files.createTempFile("ryxo-theme", ".css");
            java.nio.file.Files.write(p, css().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            p.toFile().deleteOnExit();
            scene.getStylesheets().add(p.toUri().toString());
        } catch (Exception ignored) { }
    }
}
