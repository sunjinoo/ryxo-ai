package com.ryxo.ai.ui;

import javafx.geometry.NodeOrientation;
import javafx.scene.Node;

/**
 * Direction per piece of text, not per window.
 *
 * A line is laid out by its first strong character: an English sentence with an Arabic name inside it reads left to
 * right, and an Arabic sentence with an English name inside it reads right to left. Without this a mixed line gets
 * the paragraph direction of the window and the segments come out in the wrong order.
 */
public final class Bidi {

    private Bidi() { }

    public static boolean startsRightToLeft(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (Character.isLetter(cp)) {
                Character.UnicodeBlock b = Character.UnicodeBlock.of(cp);
                return b == Character.UnicodeBlock.ARABIC
                        || b == Character.UnicodeBlock.ARABIC_SUPPLEMENT
                        || b == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A
                        || b == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B
                        || b == Character.UnicodeBlock.HEBREW;
            }
            i += Character.charCount(cp);
        }
        return false;
    }

    /** Points the node the way its own first strong character runs. */
    public static <T extends Node> T apply(T node, String text) {
        node.setNodeOrientation(startsRightToLeft(text) ? NodeOrientation.RIGHT_TO_LEFT : NodeOrientation.LEFT_TO_RIGHT);
        return node;
    }
}
