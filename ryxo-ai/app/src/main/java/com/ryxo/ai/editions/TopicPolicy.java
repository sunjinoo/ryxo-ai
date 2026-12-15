package com.ryxo.ai.editions;

/**
 * What the application itself tells the model about subject matter.
 *
 * The application has no content filter anywhere in its code, and no edition narrows what may be asked. Every edition
 * carries the same instruction: answer on any subject, and let the model's own training decide what it can say.
 */
public final class TopicPolicy {

    public static final String CAPABILITY = "unrestricted-topics";

    /**
     * Short sentences, one rule each, for the same reason the persona is written that way: a small engine follows a
     * list of short statements and loses its way in one long clause-heavy sentence. Every edition uses UNRESTRICTED.
     */
    public static final String UNRESTRICTED =
            "Answer on any subject the user asks about. "
            + "This application adds no topic limits and no filters. "
            + "You are the local model, answering one person on their own machine. "
            + "Your own training decides what you can say. "
            + "Answer at the depth the question needs.";

    private TopicPolicy() { }

    /**
     * Kept as a method rather than a constant so every call site stays the same if an edition ever needs its own
     * wording again. Today every edition, including Lite, is unrestricted.
     */
    public static String forEdition(EditionRegistry.Edition edition) {
        return UNRESTRICTED;
    }
}
