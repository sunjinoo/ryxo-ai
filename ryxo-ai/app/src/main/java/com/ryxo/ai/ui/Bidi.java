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

    /**
     * Points the node the way the interface runs, not the way its own text happens to run.
     *
     * A line whose first strong character is Latin used to become a left-to-right node, which pinned it to the left
     * edge of a right-to-left page. A field or a line belongs to the page it sits on; the Latin parts inside it are
     * runs of their own and the text engine keeps them in order.
     */
    public static <T extends Node> T apply(T node, String text) {
        node.setNodeOrientation(com.ryxo.ai.core.I18n.isRtl()
                ? NodeOrientation.RIGHT_TO_LEFT : NodeOrientation.LEFT_TO_RIGHT);
        return node;
    }
}
