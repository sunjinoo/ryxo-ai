package com.ryxo.ai.chat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Gives a conversation a name a person would recognise: what the conversation was about, in a few words, rather than
 * the first thirty characters of the first message.
 */
public final class ConversationNaming {

    private static final List<String> FILLER = Arrays.asList(
            "please", "can", "could", "would", "you", "i", "want", "need", "help", "me", "my", "the", "a", "an",
            "to", "for", "with", "about", "how", "do", "does", "is", "are", "it", "this", "that", "and",
            "ممكن", "عايز", "عاوز", "عايزة", "محتاج", "محتاجة", "ساعدني", "لو", "سمحت", "ازاي", "إزاي", "في", "من");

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
        String subject = first.trim();
        for (String marker : new String[]{"remember that ", "remember: ", "remember ", "note that ", "keep in mind that ",
                "افتكر إن ", "افتكر ان ", "افتكر ", "خلي بالك إن ", "خلي بالك ان ", "خلي بالك ", "فاكر إن ", "فاكر "}) {
            if (subject.toLowerCase().startsWith(marker)) {
                subject = subject.substring(marker.length()).trim();
                break;
            }
        }
        String cleaned = ChatService.extractFact(subject);
        if (cleaned.isEmpty()) cleaned = first;
        cleaned = cleaned.replaceAll("\\s+", " ").trim();

        List<String> words = new ArrayList<String>();
        for (String w : cleaned.split(" ")) {
            if (w.isEmpty()) continue;
            if (FILLER.contains(w.toLowerCase())) continue;
            words.add(w);
            if (words.size() == 5) break;
        }
        String name = String.join(" ", words).trim();
        if (name.isEmpty()) name = cleaned;
        if (name.length() > 40) name = name.substring(0, 40).trim();
        if (name.isEmpty()) return com.ryxo.ai.core.I18n.t("chat.conversationTitle", "date", shortDate(c.created));
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /** True when the stored title is a raw truncation of the first message rather than a name. */
    public static boolean needsRenaming(Conversation c) {
        if (c.renamed) return false;
        if (c.title == null || c.title.trim().isEmpty()) return true;
        if (c.title.length() > 42 || c.title.endsWith("...")) return true;
        String lower = c.title.toLowerCase();
        if (lower.startsWith("remember ") || lower.startsWith("note that ") || lower.startsWith("keep in mind ")
                || c.title.startsWith("افتكر") || c.title.startsWith("خلي بالك")) return true;
        for (Message m : c.messages) {
            if (m.text != null && m.text.trim().startsWith(c.title.trim())) return true;
        }
        return false;
    }

    private static String shortDate(String iso) {
        return iso == null || iso.length() < 10 ? "" : iso.substring(0, 10);
    }
}
