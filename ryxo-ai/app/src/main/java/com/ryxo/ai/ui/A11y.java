package com.ryxo.ai.ui;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputControl;

/**
 * Gives the controls a name a screen reader can say.
 *
 * <p>A field whose prompt is "Ask a question about this document" was read out as "text field" and nothing else,
 * because a prompt is a hint, not a name. Where a page already writes a prompt, that sentence becomes the name too;
 * where a control has neither, the page sets one itself. This runs after a page is built, so a page that names its own
 * controls keeps those names and only the silent ones are filled in.
 */
public final class A11y {

    private A11y() {}

    /** Fills in names for controls that have none, from the text the page already shows. */
    public static <T extends Node> T label(T root) {
        walk(root);
        return root;
    }

    private static void walk(Node n) {
        if (n instanceof TextInputControl t && blank(t.getAccessibleText()) && !blank(t.getPromptText())) {
            t.setAccessibleText(t.getPromptText().trim());
        } else if (n instanceof ComboBox<?> c && blank(c.getAccessibleText()) && !blank(c.getPromptText())) {
            c.setAccessibleText(c.getPromptText().trim());
        }
        if (n instanceof ScrollPane sp && sp.getContent() != null) walk(sp.getContent());
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) walk(c);
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
