package com.ryxo.ai.ui;

import javafx.scene.Scene;

/** The RYXO family look in a dark and a light build, with a choice of accent colour. */
public final class Theme {

    public static final String ACCENT_BLUE = "#6c7bff";
    public static final String ACCENT_TEAL = "#35e0d0";
    public static final String ACCENT_VIOLET = "#a06bff";
    public static final String ACCENT_AMBER = "#ffb03a";

    public static final String[] ACCENTS = {ACCENT_BLUE, ACCENT_TEAL, ACCENT_VIOLET, ACCENT_AMBER};
    public static final String[] ACCENT_NAMES = {"RYXO blue", "Teal", "Violet", "Amber"};

    private Theme() { }

    private static String uiFont;

    /**
     * The first of the fonts the RYXO look asks for that this machine actually has.
     *
     * JavaFX takes the first family in a CSS list and silently falls back when it is missing, and the fallback on
     * Linux has no Arabic glyphs: the letters come from another font while the line height comes from the first one,
     * so wrapped Arabic lines overlap. One family that exists, chosen once, keeps the line height and the letters
     * from the same place.
     */
    public static synchronized String uiFont() {
        if (uiFont != null) return uiFont;
        java.util.List<String> have = javafx.scene.text.Font.getFamilies();
        for (String want : new String[]{"Segoe UI", "Noto Sans Arabic", "Noto Naskh Arabic", "Noto Kufi Arabic",
                "Tahoma", "Arial", "DejaVu Sans"}) {
            for (String f : have) if (f.equalsIgnoreCase(want)) { uiFont = f; return uiFont; }
        }
        uiFont = javafx.scene.text.Font.getDefault().getFamily();
        return uiFont;
    }

    /** Accepts a hex colour or one of the names an older settings file may hold, and never returns anything else. */
    public static String accentHex(String value) {
        if (value == null || value.isEmpty()) return ACCENT_BLUE;
        if (value.matches("#[0-9a-fA-F]{6}")) return value;
        String v = value.toLowerCase();
        if (v.contains("teal") || v.contains("turquoise")) return ACCENT_TEAL;
        if (v.contains("violet") || v.contains("purple")) return ACCENT_VIOLET;
        if (v.contains("amber") || v.contains("orange") || v.contains("gold")) return ACCENT_AMBER;
        return ACCENT_BLUE;
    }

    public static String css(boolean dark, String accent) {
        return css(Skins.forMode(dark), accent);
    }

    /** The stylesheet for one skin, with the owner's accent colour when they have picked one of their own. */
    public static String css(Skins.Skin skin, String accent) {
        Skins.Skin k = skin == null ? Skins.MIDNIGHT : skin;
        String bg = k.bg;
        String panel = k.panel;
        String card = k.card;
        String cardHi = k.cardHi;
        String line = k.line;
        String text = k.text;
        String dim = k.dim;
        String second = k.second;
        String codeBg = k.codeBg;
        String acc = accentHex(accent == null || accent.isEmpty() ? k.accent : accent);
        return ".root{-fx-font-family:'" + uiFont() + "';-fx-font-size:13px;"
                + "-fx-background-color:" + bg + ";}"
                + ".sidebar{-fx-background-color:" + panel + ";-fx-padding:10;}"
                + ".panel{-fx-background-color:" + panel + ";-fx-padding:14;}"
                + ".card{-fx-background-color:" + card + ";-fx-background-radius:10;-fx-padding:10;}"
                + ".bubble-user{-fx-background-color:" + cardHi + ";-fx-background-radius:10;-fx-padding:10;}"
                + ".bubble-lisa{-fx-background-color:" + card + ";-fx-background-radius:10;-fx-padding:10;}"
                + ".code{-fx-font-family:'DejaVu Sans Mono',monospace;-fx-background-color:" + codeBg + ";"
                + "-fx-text-fill:" + second + ";-fx-padding:8;-fx-background-radius:8;}"
                + ".label{-fx-text-fill:" + text + ";}"
                + ".dim{-fx-text-fill:" + dim + ";}"
                + ".convmenu{-fx-background-color:transparent;-fx-padding:0 2 0 2;}"
                + ".convmenu > .arrow-button{-fx-padding:0;}"
                + ".convmenu > .arrow-button > .arrow{-fx-padding:0;}"
                + ".convtagn{-fx-border-color:" + line + ";-fx-border-radius:3;-fx-padding:0 4 0 4;-fx-font-size:10px;}"
                + ".brand{-fx-text-fill:" + text + ";-fx-font-size:16px;-fx-font-weight:bold;}"
                + ".button{-fx-background-color:" + cardHi + ";-fx-text-fill:" + text + ";-fx-background-radius:8;}"
                + ".button:hover{-fx-background-color:" + line + ";}"
                // White on the accent is not always readable: measured on the shipped palettes, white on
                // Obsidian's accent is 2.4:1 and on Dusk's 3.5:1. The label colour is picked by contrast instead.
                + ".primary{-fx-background-color:" + acc + ";-fx-text-fill:" + onAccent(acc) + ";-fx-background-radius:8;}"
                + ".nav{-fx-background-color:transparent;-fx-text-fill:" + dim + ";-fx-alignment:center-left;"
                + "-fx-padding:7 10 7 10;-fx-background-radius:8;}"
                + ".nav:hover{-fx-background-color:" + card + ";-fx-text-fill:" + text + ";}"
                + ".list-view,.list-cell{-fx-background-color:transparent;-fx-text-fill:" + text + ";}"
                + ".list-cell:filled:selected{-fx-background-color:" + cardHi + ";}"
                + ".text-field,.text-area{-fx-background-color:" + card + ";-fx-text-fill:" + text + ";"
                + "-fx-prompt-text-fill:" + dim + ";-fx-background-radius:8;}"
                + ".combo-box{-fx-background-color:" + card + ";-fx-text-fill:" + text + ";}"
                // The permission picker is a ChoiceBox, which carries its own style class and paints its face
                // and its arrow itself; without these rules it kept the light default face and the value
                // printed light on light.
                + ".choice-box{-fx-background-color:" + card + ";-fx-background-radius:8;}"
                + ".choice-box .label{-fx-text-fill:" + text + ";}"
                + ".choice-box .arrow{-fx-background-color:" + dim + ";}"
                + ".choice-box .context-menu{-fx-background-color:" + panel + ";}"
                + ".choice-box .menu-item .label{-fx-text-fill:" + text + ";}"
                // A combo box paints itself through its base and shows its value in a cell, so the plain
                // .combo-box rule left it light grey with light grey text: the chosen permission was unreadable.
                + ".combo-box-base{-fx-background-color:" + card + ";-fx-background-radius:8;}"
                + ".combo-box .list-cell{-fx-background-color:transparent;-fx-text-fill:" + text + ";}"
                + ".combo-box .arrow{-fx-background-color:" + dim + ";}"
                + ".combo-box-popup .list-view{-fx-background-color:" + panel + ";}"
                + ".combo-box-popup .list-cell{-fx-text-fill:" + text + ";}"
                + ".status{-fx-background-color:" + panel + ";-fx-padding:6 10 6 10;}"
                + ".text-area .content{-fx-background-color:" + card + ";-fx-background-radius:8;}"
                + ".text-area .scroll-pane,.text-area .scroll-pane .viewport{-fx-background-color:transparent;}"
                + ".list-view .scroll-bar:horizontal{-fx-opacity:0;-fx-pref-height:0;-fx-max-height:0;}"
                + ".scroll-bar{-fx-background-color:transparent;}"
                + ".scroll-bar .thumb{-fx-background-color:" + line + ";-fx-background-radius:4;}"
                + ".scroll-bar .increment-button,.scroll-bar .decrement-button{-fx-opacity:0;}"
                + ".scroll-bar .increment-arrow,.scroll-bar .decrement-arrow{-fx-opacity:0;}"
                + ".list-cell{-fx-padding:6 8 6 8;-fx-background-radius:8;}"
                + ".context-menu{-fx-background-color:" + card + ";-fx-background-radius:8;}"
                + ".menu-item .label{-fx-text-fill:" + text + ";}"
                + ".menu-item:focused{-fx-background-color:" + cardHi + ";}"
                + ".convmenu{-fx-background-color:transparent;-fx-text-fill:" + dim + ";-fx-padding:0 4 0 4;-fx-font-size:15px;}"
                + ".chip{-fx-background-color:" + card + ";-fx-text-fill:" + dim + ";-fx-background-radius:20;"
                + "-fx-padding:3 10 3 10;}";
    }

    public static void apply(Scene scene, boolean dark, String accent) {
        apply(scene, Skins.forMode(dark), accent);
    }

    /** White or near-black, whichever reads better on this colour. */
    static String onAccent(String hex) {
        return contrast("#ffffff", hex) >= contrast("#101010", hex) ? "#ffffff" : "#101010";
    }

    private static double contrast(String a, String b) {
        double la = luminance(a), lb = luminance(b);
        double hi = Math.max(la, lb), lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double luminance(String hex) {
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        double r = Integer.parseInt(h.substring(0, 2), 16) / 255.0;
        double g = Integer.parseInt(h.substring(2, 4), 16) / 255.0;
        double b = Integer.parseInt(h.substring(4, 6), 16) / 255.0;
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b);
    }

    private static double channel(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    public static void apply(Scene scene, Skins.Skin skin, String accent) {
        scene.getRoot().getStyleClass().add("root");
        try {
            java.nio.file.Path p = java.nio.file.Files.createTempFile("ryxo-theme", ".css");
            java.nio.file.Files.write(p, css(skin, accent).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            p.toFile().deleteOnExit();
            scene.getStylesheets().clear();
            scene.getStylesheets().add(p.toUri().toString());
        } catch (Exception ignored) { }
    }
}
