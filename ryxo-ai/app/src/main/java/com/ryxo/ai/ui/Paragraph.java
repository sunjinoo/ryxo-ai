package com.ryxo.ai.ui;

import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;

/**
 * A paragraph whose lines cannot land on top of each other.
 *
 * A wrapped label lays its own lines out, and for Arabic inside a window that runs right to left that layout puts the
 * lines in the wrong places: they overlap, or the last one is cut off at the card edge. So a translated paragraph
 * carries its own line breaks, written where the sentence breaks, and every line becomes a label of its own with
 * wrapping off. English text, which has no authored breaks, still uses one wrapped label.
 */
public final class Paragraph {

    private Paragraph() { }

    /** Splits an authored paragraph ("\n" between lines) into one single-line label per line. */
    public static Region of(String text, String styleClass) {
        String t = text == null ? "" : text.replace("\\n", "\n");
        if (!t.contains("\n")) {
            Label one = new Label(t);
            one.setWrapText(true);
            one.getStyleClass().add(styleClass);
            one.setTextAlignment(TextAlignment.RIGHT);
            one.setMaxWidth(Double.MAX_VALUE);
            return one;
        }
        VBox box = new VBox(3);
        for (String line : t.split("\n")) {
            Label l = new Label(line);
            l.setWrapText(false);
            l.getStyleClass().add(styleClass);
            l.setTextAlignment(TextAlignment.RIGHT);
            l.setMaxWidth(Double.MAX_VALUE);
            box.getChildren().add(l);
        }
        return box;
    }
}
