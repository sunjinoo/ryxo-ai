package com.ryxo.ai.voice;

import java.util.List;

/**
 * The six ways Lisa speaks: one Egyptian voice, six paces and pitches.
 *
 * A profile is a set of speech parameters handed to the engine that is actually installed: pace, pitch and the voice
 * the engine should prefer. It is not a recording, it is not a different speaker, and it never claims a sound the
 * machine cannot make. All six are the female Egyptian voice, because that is the one voice this build carries: there
 * is no male voice and no named third-party voice in it. The voice page says which engine is speaking.
 */
public final class VoiceProfile {

    public final String id;
    public final String name;
    public final String nameAr;
    public final String description;
    public final int wordsPerMinute;
    public final int pitch;
    public final String preferredVoice;
    /** Who this voice is: "female" speaks as Lisa, "male" as Alex. */
    public final String persona;

    private VoiceProfile(String id, String name, String nameAr, String description,
                         int wordsPerMinute, int pitch, String preferredVoice, String persona) {
        this.id = id;
        this.name = name;
        this.nameAr = nameAr;
        this.description = description;
        this.wordsPerMinute = wordsPerMinute;
        this.pitch = pitch;
        this.preferredVoice = preferredVoice;
        this.persona = persona;
    }

    public static final List<VoiceProfile> ALL = List.of(
            new VoiceProfile("soft", "Soft", "هادئ", "Quiet and unhurried, for late sessions.", 150, 46, "arabic", "female"),
            new VoiceProfile("natural", "Natural", "طبيعي", "The default: an ordinary pace and a middle pitch.", 168, 52, "arabic", "female"),
            new VoiceProfile("energetic", "Energetic", "نشيط", "Quicker and brighter, for short answers.", 192, 62, "arabic", "female"),
            new VoiceProfile("deep", "Deep", "عميق", "Low and deliberate, close to a narration voice.", 132, 32, "arabic", "female"),
            new VoiceProfile("clear", "Clear", "واضح", "Even and unhurried, for numbers and technical readings.", 155, 48, "arabic", "female"),
            new VoiceProfile("friendly", "Friendly", "ودود", "Warmer and a little slower, for conversation.", 160, 56, "arabic", "female"));

    public static VoiceProfile byId(String id) {
        for (VoiceProfile p : ALL) if (p.id.equals(id)) return p;
        return ALL.get(1);
    }

    public static String defaultId() { return "natural"; }
}
