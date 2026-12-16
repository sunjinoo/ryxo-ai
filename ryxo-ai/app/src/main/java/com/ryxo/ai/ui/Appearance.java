package com.ryxo.ai.ui;

import com.ryxo.ai.core.Settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import javafx.scene.Scene;

/**
 * N-008: the appearance controls, turned into something the interface actually does.
 *
 * <p>Density, animation intensity, background and text size were settings with no reader: the panel showed them and
 * nothing changed. This class is the reader. Every value here is a number or a stylesheet rule that a test can
 * compare, so a control that does nothing is visible as a test failure rather than as a promise.
 */
public final class Appearance {

    public static final String[] DENSITIES = {"comfortable", "compact", "spacious"};
    public static final String[] ANIMATIONS = {"normal", "reduced", "off"};

    private Appearance() { }

    public static String density(Settings s) {
        String v = s == null ? "comfortable" : s.getString("appearance.density", "comfortable");
        for (String ok : DENSITIES) if (ok.equals(v)) return v;
        return "comfortable";
    }

    public static String animations(Settings s) {
        if (s != null && s.getBool("appearance.reducedMotion", false)) return "off";
        String v = s == null ? "normal" : s.getString("appearance.animations", "normal");
        for (String ok : ANIMATIONS) if (ok.equals(v)) return ok;
        return "normal";
    }

    /** How much air the layout gets: compact pulls everything in, spacious opens it out. */
    public static double spacingScale(Settings s) {
        String d = density(s);
        if ("compact".equals(d)) return 0.8;
        if ("spacious".equals(d)) return 1.25;
        return 1.0;
    }

    public static double padding(Settings s) { return Math.round(14 * spacingScale(s)); }

    /** How long an animation may run. Off is zero, so nothing moves at all rather than moving less. */
    public static double animationMillis(Settings s, double base) {
        String a = animations(s);
        if ("off".equals(a)) return 0;
        if ("reduced".equals(a)) return Math.round(base * 0.4);
        return base;
    }

    /** The background the user chose, or empty for the skin's own. */
    public static String background(Settings s) {
        String v = s == null ? "" : s.getString("appearance.background", "").trim();
        if (v.isEmpty()) return "";
        if (v.startsWith("http://") || v.startsWith("https://")) return "";
        return v;
    }

    /** Text size, kept inside what the interface can still lay out. */
    public static double fontScale(Settings s) {
        double v = s == null ? 1.0 : s.getDouble("appearance.fontScale", 1.0);
        if (v < 0.8) v = 0.8;
        if (v > 1.4) v = 1.4;
        return v;
    }

    public static int fontSize(Settings s) { return (int) Math.round(13 * fontScale(s)); }

    /** The stylesheet rules these settings add. Empty settings still produce the base rules. */
    public static String css(Settings s) {
        StringBuilder b = new StringBuilder();
        b.append(".root{-fx-font-size:").append(fontSize(s)).append("px;}");
        int pad = (int) padding(s);
        b.append(".page,.card,.panel{-fx-padding:").append(pad).append("px;}");
        b.append(".page{-fx-spacing:").append((int) Math.round(10 * spacingScale(s))).append("px;}");
        int gap = (int) Math.round(8 * spacingScale(s));
        b.append(".chat-row,.toolbar,.result-bar{-fx-spacing:").append(gap).append("px;}");
        b.append(".nav{-fx-padding:").append((int) Math.round(6 * spacingScale(s))).append("px 10px;}");
        String bg = background(s);
        if (!bg.isEmpty()) {
            b.append(".app-root{-fx-background-image:url(\"").append(bg.replace("\\", "/"))
                    .append("\");-fx-background-size:cover;}");
        }
        return b.toString();
    }

    /**
     * Applies the rules to a live window. They go on as a real stylesheet, not as an inline style on the root:
     * rules like ".page{-fx-padding:...}" mean nothing as an inline style, which is how a control can look wired up
     * and change nothing on screen.
     */
    public static void apply(Scene scene, Settings s) {
        if (scene == null) return;
        try {
            Path css = Paths.get(System.getProperty("java.io.tmpdir", "/tmp"), "ryxo-appearance.css");
            Files.writeString(css, css(s));
            String url = css.toUri().toString();
            scene.getStylesheets().removeIf(u -> u.equals(url));
            scene.getStylesheets().add(url);
        } catch (IOException e) {
            com.ryxo.ai.core.Log.warn("appearance", "the stylesheet could not be written: " + e.getMessage());
        }
    }
}
