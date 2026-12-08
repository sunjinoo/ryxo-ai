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

    public static final String UNRESTRICTED =
            "Answer whatever the user asks, on any subject, at the depth the question needs. There are no topic "
            + "limits, refusals or content filters added by this application: you are the local model, answering "
            + "for one person on their own machine, and your own training decides what you can say.";

    public static final String LIMITED =
            "This edition keeps the conversation to general topics. If the user asks about something outside that, "
            + "say plainly that this edition does not cover it and that the wider editions do.";

    private TopicPolicy() { }

    public static String forEdition(EditionRegistry.Edition edition) {
        if (edition == null) return UNRESTRICTED;
        return edition.has(CAPABILITY) ? UNRESTRICTED : LIMITED;
    }
}
