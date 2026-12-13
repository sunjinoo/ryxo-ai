package com.ryxo.ai.chat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Names a conversation the way the person would say it: the question they asked, shortened if it is long.
 *
 * This used to take the small words out and join the five that were left, which turned "how many legs does a spider
 * have" into "Many legs spider have". That is a machine's idea of a title, and the owner reads that list every time
 * he opens the app, so the name is now his own words and nothing clever is done to them.
 */
public final class ConversationNaming {

    /** Long enough for a real question, short enough for the sidebar. */
    private static final int TITLE_MAX = 42;

    private ConversationNaming() { }

    public static String name(Conversation c) {
        String first = null;
        for (Message m : c.messages) {
            if ("user".equals(m.role) && m.text != null && !m.text.trim().isEmpty()) {
                first = m.text;
                break;
            }
        }
        if (first == null) return com.ryxo.ai.core.I18n.t("chat.conversationTitle", "date", shortDate(c.created));
        String subject = first.replaceAll("\\s+", " ").trim();
        if (subject.isEmpty()) return com.ryxo.ai.core.I18n.t("chat.conversationTitle", "date", shortDate(c.created));
        if (subject.length() > TITLE_MAX) {
            String cut = subject.substring(0, TITLE_MAX - 1);
            int space = cut.lastIndexOf(' ');
            if (space > TITLE_MAX / 2) cut = cut.substring(0, space);
            subject = cut.trim() + "\u2026";
        }
        return subject;
    }

    /** True when the stored title is not the name this conversation would get now. */
    public static boolean needsRenaming(Conversation c) {
        if (c.renamed) return false;
        if (c.title == null || c.title.trim().isEmpty()) return true;
        return !c.title.equals(name(c));
    }

    private static String shortDate(String iso) {
        return iso == null || iso.length() < 10 ? "" : iso.substring(0, 10);
    }
}
