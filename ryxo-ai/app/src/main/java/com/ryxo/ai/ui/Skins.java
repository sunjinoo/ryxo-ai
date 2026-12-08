package com.ryxo.ai.ui;

/**
 * The five colour schemes RYXO AI ships with. A skin changes colours only: the same panels, the same spacing, the
 * same shape. Daylight and Sand are light, Dusk and Midnight are dark, Obsidian is black.
 */
public final class Skins {

    public static final class Skin {
        public final String id;
        public final String name;
        public final boolean dark;
        public final String bg;
        public final String panel;
        public final String card;
        public final String cardHi;
        public final String line;
        public final String text;
        public final String dim;
        public final String second;
        public final String codeBg;
        public final String accent;

        Skin(String id, String name, boolean dark, String bg, String panel, String card, String cardHi,
             String line, String text, String dim, String second, String codeBg, String accent) {
            this.id = id;
            this.name = name;
            this.dark = dark;
            this.bg = bg;
            this.panel = panel;
            this.card = card;
            this.cardHi = cardHi;
            this.line = line;
            this.text = text;
            this.dim = dim;
            this.second = second;
            this.codeBg = codeBg;
            this.accent = accent;
        }
    }

    public static final Skin DAYLIGHT = new Skin("daylight", "Daylight", false,
            "#f4f7fc", "#ffffff", "#eaeff8", "#dde5f4", "#c6d2e6", "#101a2c", "#5b6b86", "#0d8f86",
            "#f0f3fa", "#3b5bdb");

    public static final Skin SAND = new Skin("sand", "Sand", false,
            "#fbf6ee", "#fffdf9", "#f4ebdd", "#ecdfcc", "#dccdb6", "#2b2318", "#7a6a55", "#a8642a",
            "#f7efe2", "#c2703a");

    public static final Skin DUSK = new Skin("dusk", "Dusk", true,
            "#120c18", "#171020", "#1e1529", "#2a1e3a", "#3a2b4d", "#efe6fb", "#a795bd", "#d59bff",
            "#0e0914", "#a06bff");

    public static final Skin MIDNIGHT = new Skin("midnight", "Midnight", true,
            "#070b14", "#0a101c", "#0e1626", "#14203a", "#26344a", "#e8eefb", "#8fa0bb", "#35e0d0",
            "#060a12", "#6c7bff");

    public static final Skin OBSIDIAN = new Skin("obsidian", "Obsidian", true,
            "#000000", "#050505", "#0a0a0a", "#151515", "#242424", "#f2f2f2", "#9a9a9a", "#c9c9c9",
            "#000000", "#9aa7b8");

    public static final Skin[] ALL = {DAYLIGHT, SAND, DUSK, MIDNIGHT, OBSIDIAN};

    public static final String DEFAULT_ID = "midnight";

    public static Skin byId(String id) {
        if (id != null) for (Skin s : ALL) if (s.id.equals(id)) return s;
        return MIDNIGHT;
    }

    /** What a settings file written before skins existed means: its dark switch decides between the two defaults. */
    public static Skin forMode(boolean dark) {
        return dark ? MIDNIGHT : DAYLIGHT;
    }

    private Skins() { }
}
