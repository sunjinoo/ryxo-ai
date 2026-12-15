package com.ryxo.ai.chat;

import com.ryxo.ai.core.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * N-007: the personalisation the user can inspect and switch off.
 *
 * <p>Each part is one setting under "personal." and is reported with the exact words it adds to the model's
 * instructions, so the panel shows what is on instead of describing it. With the master switch off, nothing from
 * here reaches the model. The local context (memory, earlier conversations, approved sources and the summary of this
 * conversation) can be switched off on its own, without touching the rest.
 */
public final class Personalisation {

    /** One part: the setting it comes from, whether it is on, and the words it adds. */
    public static final class Part {
        public final String key;
        public final String label;
        public final boolean on;
        public final String text;

        Part(String key, String label, boolean on, String text) {
            this.key = key;
            this.label = label;
            this.on = on;
            this.text = text;
        }
    }

    /** Saved instructions are cut here: the smallest model cannot carry a page of them and starts to loop. */
    public static final int MAX_INSTRUCTIONS = 600;

    public static final String[] STYLES = {"concise", "balanced", "detailed"};
    public static final String[] LANGUAGES = {"auto", "en", "ar-eg", "ar"};

    private Personalisation() { }

    public static boolean enabled(Settings s) { return s == null || s.getBool("personal.enabled", true); }

    public static boolean useContext(Settings s) { return s == null || s.getBool("personal.useContext", true); }

    public static String style(Settings s) {
        String v = s == null ? "balanced" : s.getString("personal.style", "balanced");
        for (String ok : STYLES) if (ok.equals(v)) return v;
        return "balanced";
    }

    public static String language(Settings s) {
        String v = s == null ? "auto" : s.getString("personal.language", "auto");
        for (String ok : LANGUAGES) if (ok.equals(v)) return v;
        return "auto";
    }

    public static String instructions(Settings s) {
        String v = s == null ? "" : s.getString("personal.instructions", "").trim();
        if (v.length() > MAX_INSTRUCTIONS) v = v.substring(0, MAX_INSTRUCTIONS).trim();
        return v;
    }

    /** The exact words the style adds. Balanced adds none: the persona is already direct. */
    public static String styleText(String style) {
        if ("concise".equals(style)) {
            return "Keep answers short: a couple of sentences unless the user asks for more.";
        }
        if ("detailed".equals(style)) {
            return "Give fuller answers: explain the reasoning and add the steps when they help.";
        }
        return "";
    }

    public static String languageText(String language) {
        if ("en".equals(language)) return "Answer in English even when the user writes in another language.";
        if ("ar-eg".equals(language)) return "Answer in Egyptian Arabic, the way people speak it.";
        if ("ar".equals(language)) return "Answer in Arabic.";
        return "";
    }

    /** Every part, on or off, with its words. This is what the panel lists. */
    public static List<Part> parts(Settings s) {
        List<Part> out = new ArrayList<Part>();
        boolean on = enabled(s);
        String st = styleText(style(s));
        String lt = languageText(language(s));
        String ins = instructions(s);
        out.add(new Part("personal.style", "Response style: " + style(s), on && !st.isEmpty(), st));
        out.add(new Part("personal.language", "Answer language: " + language(s), on && !lt.isEmpty(), lt));
        out.add(new Part("personal.instructions", "Saved instructions", on && !ins.isEmpty(),
                ins.isEmpty() ? "" : "The user's own standing instructions for how you answer:\n" + ins));
        out.add(new Part("personal.useContext", "Local context", useContext(s), ""));
        return out;
    }

    /** The exact block appended to the model's instructions. Empty when the master switch is off. */
    public static String block(Settings s) {
        if (!enabled(s)) return "";
        StringBuilder b = new StringBuilder();
        for (Part p : parts(s)) {
            if ("personal.useContext".equals(p.key) || !p.on || p.text.isEmpty()) continue;
            if (b.length() > 0) b.append("\n");
            b.append(p.text);
        }
        return b.toString();
    }

    /** One line per part, for the panel's preview: what is on and what it says. */
    public static String describe(Settings s) {
        if (!enabled(s)) return "Personalisation is off. Nothing from this page is sent to the model.";
        StringBuilder b = new StringBuilder();
        for (Part p : parts(s)) {
            b.append(p.label).append(": ").append(p.on ? "on" : "off");
            if (p.on && !p.text.isEmpty()) b.append(" - ").append(p.text.replace("\n", " "));
            b.append("\n");
        }
        return b.toString().trim();
    }

    /** Pushes the current settings into the context builder: at start-up and whenever a setting changes. */
    public static void apply(Settings s) {
        ContextBuilder.personalBlock = block(s);
        ContextBuilder.useContext = useContext(s);
    }
}
