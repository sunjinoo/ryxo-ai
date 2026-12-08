package com.ryxo.ai.voice.tts;

import java.util.ArrayList;
import java.util.List;

/** Prepares Arabic text for speech: strips markup, normalises a few letters, and splits it into speakable pieces. */
public final class ArabicTextNormalizer {

    private ArabicTextNormalizer() {}

    public static String clean(String text) {
        String t = text == null ? "" : text;
        t = t.replaceAll("```.*?```", " ").replaceAll("`[^`]*`", " ");
        t = t.replaceAll("\\[\\[[^]]*]]", " ");
        t = t.replaceAll("[*_#>]+", " ");
        t = t.replaceAll("https?://\\S+", " ");
        t = t.replace('\u0640', ' ');
        t = t.replaceAll("[\\u064B-\\u0652]", "");
        t = t.replace('\u0623', '\u0627').replace('\u0625', '\u0627').replace('\u0622', '\u0627');
        t = t.replace('\u0649', '\u064A');
        return t.replaceAll("\\s+", " ").trim();
    }

    public static List<String> chunks(String text, int maxChars) {
        String clean = clean(text);
        List<String> out = new ArrayList<String>();
        if (clean.isEmpty()) return out;
        String[] sentences = clean.split("(?<=[.!?\\u061f\\u060c])\\s+");
        StringBuilder current = new StringBuilder();
        for (String s : sentences) {
            if (current.length() + s.length() > maxChars && current.length() > 0) {
                out.add(current.toString().trim());
                current.setLength(0);
            }
            if (s.length() > maxChars) {
                for (int i = 0; i < s.length(); i += maxChars) {
                    out.add(s.substring(i, Math.min(s.length(), i + maxChars)).trim());
                }
            } else {
                current.append(s).append(' ');
            }
        }
        if (current.length() > 0) out.add(current.toString().trim());
        return out;
    }
}
