package com.ryxo.ai.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Interface text. Keys come from /i18n/<lang>.tsv; a missing key falls back to English, then to the key itself. */
public final class I18n {
    public static final String[] AVAILABLE = {"en", "ar"};
    private static String lang = "en";
    private static final Map<String, String> strings = new LinkedHashMap<String, String>();
    private static final Map<String, String> fallback = new LinkedHashMap<String, String>();
    private static final List<Runnable> listeners = new ArrayList<Runnable>();

    private I18n() {}

    public static synchronized void load(String language) {
        if (language == null || language.isEmpty()) language = "en";
        fallback.clear();
        fallback.putAll(read("en"));
        strings.clear();
        if ("en".equals(language)) strings.putAll(fallback);
        else strings.putAll(read(language));
        lang = language;
        for (Runnable r : new ArrayList<Runnable>(listeners)) {
            try { r.run(); } catch (RuntimeException e) { Log.warn("i18n", "listener failed: " + e); }
        }
    }

    private static Map<String, String> read(String language) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        InputStream in = I18n.class.getResourceAsStream("/i18n/" + language + ".tsv");
        if (in == null) {
            Log.warn("i18n", "no translation file for " + language);
            return out;
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                out.put(line.substring(0, tab), line.substring(tab + 1));
            }
        } catch (IOException e) {
            Log.warn("i18n", "cannot read " + language + ": " + e.getMessage());
        }
        return out;
    }

    public static String lang() { return lang; }

    public static boolean isRtl() { return "ar".equals(lang); }

    public static String t(String key) {
        String v = strings.get(key);
        if (v == null) v = fallback.get(key);
        return v != null ? v : key;
    }

    /** Catalogue text when the catalogue has the key, otherwise the caller's own value (data, not interface text). */
    public static String or(String key, String fallback) {
        String v = strings.get(key);
        if (v == null) v = fallback;
        return v;
    }

    public static String t(String key, Object... args) {
        String v = t(key);
        for (int i = 0; i + 1 < args.length; i += 2) v = v.replace("{" + args[i] + "}", String.valueOf(args[i + 1]));
        return v;
    }

    public static void addListener(Runnable r) { listeners.add(r); }

    public static int coverage(String language) {
        Map<String, String> l = read(language);
        Map<String, String> en = read("en");
        if (en.isEmpty()) return 0;
        int n = 0;
        for (String k : en.keySet()) if (l.containsKey(k)) n++;
        return (int) Math.round(100.0 * n / en.size());
    }
}
