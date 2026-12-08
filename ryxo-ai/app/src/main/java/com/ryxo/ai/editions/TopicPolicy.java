package com.ryxo.ai.editions;

/**
 * What the application itself tells the model about subject matter.
 *
 * The application has no content filter anywhere in its code. This only decides whether the instructions sent with a
 * conversation carry a topic scope, and that follows the edition: where the edition carries
 * "unrestricted-topics" the model is told to answer on any subject, and where it does not the conversation stays
 * within general topics. The model's own training is always the thing that decides what it can answer.
 */
public final class TopicPolicy {

    public static final String CAPABILITY = "unrestricted-topics";

    /**
     * Short sentences, one rule each, for the same reason the persona is written that way: a small engine follows a
     * list of short statements and loses its way in one long clause-heavy sentence. The Max and Infinity editions
     * use UNRESTRICTED; the smaller editions use LIMITED.
     */
    public static final String UNRESTRICTED =
            "Answer on any subject the user asks about. "
            + "This application adds no topic limits and no filters. "
            + "You are the local model, answering one person on their own machine. "
            + "Your own training decides what you can say. "
            + "Answer at the depth the question needs.";

    public static final String LIMITED =
            "This edition stays within general topics. "
            + "If the user asks about something outside them, say so plainly. "
            + "Tell the user that the wider editions cover it.";

    private TopicPolicy() { }

    public static String forEdition(EditionRegistry.Edition edition) {
        if (edition == null) return UNRESTRICTED;
        return edition.has(CAPABILITY) ? UNRESTRICTED : LIMITED;
    }
}
