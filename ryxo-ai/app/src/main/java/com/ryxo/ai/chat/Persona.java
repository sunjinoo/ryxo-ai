package com.ryxo.ai.chat;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.voice.VoiceProfile;

/**
 * Who the assistant is, as one place.
 *
 * The voice the user picks decides the assistant's name and the words that describe her or him: a female voice is
 * Lisa, a male voice is Alex. Every label that names the assistant as a person is read from here, so a third voice
 * later is a new block of strings and one more entry in this class, not a search through the interface.
 *
 * The name is never stored in a message. A stored conversation keeps the words that were said; the label beside it
 * is resolved when it is drawn, so switching voice later renames the labels and leaves the transcript alone.
 */
public final class Persona {

    public static final String FEMALE = "female";
    public static final String MALE = "male";

    private static volatile String current = FEMALE;

    private Persona() { }

    /** Takes the persona from the voice profile the user selected. */
    public static void useVoiceProfile(String voiceProfileId) {
        current = VoiceProfile.byId(voiceProfileId).persona;
    }

    public static void set(String persona) {
        current = MALE.equals(persona) ? MALE : FEMALE;
    }

    public static String id() {
        return current;
    }

    /** The name the assistant carries in the interface: Lisa for a female voice, Alex for a male one. */
    public static String name() {
        return I18n.t("persona." + current + ".name");
    }

    /** A string about the assistant as a person, in the gender of the selected voice. */
    public static String t(String key, Object... args) {
        return I18n.t("persona." + current + "." + key, args);
    }
}
