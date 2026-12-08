package com.ryxo.ai.voice.tts;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Line;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;

/**
 * Plays a generated WAV through the machine's output device.
 *
 * <p>The speech model writes 24 kHz mono 16-bit WAV, which is not a format every sound card accepts: a Windows mixer
 * that only offers 44.1 or 48 kHz rejects a clip opened on the model's own format with "no line matching interface
 * Clip supporting format PCM_SIGNED 24000.0 Hz". That is why the voice files sat on disk and nothing came out of the
 * speaker. This class asks the device what it will take, converts the stream to that format, and writes it to a line
 * that is actually open, so the reason for a failure is the device's own message rather than a missing line.
 */
public final class AudioOut {

    private AudioOut() { }

    private static volatile SourceDataLine active;

    /** The device the user chose by name, or "" for the system default. Never silently ignored. */
    private static volatile String preferred = "";

    /** Sends speech to one named device. An empty name goes back to the system default. */
    public static void useDevice(String name) {
        preferred = name == null ? "" : name.trim();
    }

    /** The device speech is going to: the chosen name, or "" for the system default. */
    public static String device() { return preferred; }

    /** Every device on this machine that can play a sound, by name, in the order the system lists them. */
    public static List<String> devices() {
        List<String> names = new ArrayList<String>();
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            try {
                Mixer mixer = AudioSystem.getMixer(info);
                for (Line.Info li : mixer.getSourceLineInfo()) {
                    if (li instanceof DataLine.Info && SourceDataLine.class.isAssignableFrom(li.getLineClass())) {
                        String name = info.getName();
                        if (!names.contains(name)) names.add(name);
                        break;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return names;
    }

    private static Mixer.Info find(String name) {
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            if (info.getName().equals(name)) return info;
        }
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            if (info.getName().contains(name)) return info;
        }
        return null;
    }

    /**
     * Silence the speaker now. Closing the open line is what makes stop immediate: waiting for the write loop to
     * notice a flag leaves the sentence already handed to the device still playing.
     */
    public static void stop() {
        SourceDataLine line = active;
        if (line == null) return;
        try {
            line.stop();
            line.flush();
            line.close();
        } catch (Throwable ignored) {
        }
    }

    /** True when some output device can be opened at all. False on a machine with no sound card. */
    public static boolean available() {
        try {
            return openFormat(new AudioFormat(24000f, 16, 1, true, false)) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The format the output device will actually accept for this shape of audio, or null when nothing can be opened.
     * Same channel count and sample size, a sample rate the device lists.
     */
    public static AudioFormat openFormat(AudioFormat wanted) {
        SourceDataLine line = tryOpen(wanted);
        if (line != null) {
            AudioFormat got = line.getFormat();
            line.close();
            return got;
        }
        for (AudioFormat candidate : supported()) {
            if (candidate.getChannels() != wanted.getChannels()) continue;
            if (candidate.getSampleSizeInBits() != wanted.getSampleSizeInBits()) continue;
            if (candidate.getEncoding() != AudioFormat.Encoding.PCM_SIGNED) continue;
            SourceDataLine l = tryOpen(candidate);
            if (l != null) {
                AudioFormat got = l.getFormat();
                l.close();
                return got;
            }
        }
        return null;
    }

    /** Plays the whole file, stopping early when keepGoing turns false. Returns the frames written. */
    /** How many times audio has been handed to the device since the process started. Used by the tests. */
    private static final java.util.concurrent.atomic.AtomicInteger PLAYS = new java.util.concurrent.atomic.AtomicInteger();

    public static int plays() { return PLAYS.get(); }

    public static long play(Path wav, BooleanSupplier keepGoing) throws Exception {
        return play(wav, keepGoing, 1.0);
    }

    /**
     * Plays at a pace: 1.0 is the model's own speed, 1.15 a little quicker. The clip is read faster and the device
     * converter resamples it, so the pace is audible and the length of the sound changes with it. It carries the
     * pitch with it, which is what makes a "deeper" or "brighter" profile a real difference and not a label.
     */
    public static long play(Path wav, BooleanSupplier keepGoing, double speed) throws Exception {
        PLAYS.incrementAndGet();
        AudioInputStream raw = AudioSystem.getAudioInputStream(wav.toFile());
        AudioInputStream source = raw;
        try {
            AudioFormat base = raw.getFormat();
            AudioFormat target = openFormat(base);
            if (target == null) {
                throw new LineUnavailableException((preferred.isEmpty() ? "no output device will play "
                        : "the chosen output device (" + preferred + ") will not play ") + describe(base)
                        + "; the machine reports " + AudioSystem.getMixerInfo().length + " audio mixer(s)");
            }
            SourceDataLine line = tryOpen(target);
            if (line == null) throw new LineUnavailableException("the output device refused " + describe(target));
            AudioInputStream in = same(base, target) ? source : AudioSystem.getAudioInputStream(target, source);
            long frames = 0;
            active = line;
            try {
                line.start();
                byte[] all = in.readAllBytes();
                byte[] audio = Math.abs(speed - 1.0) > 0.001 ? resample(all, target, speed) : all;
                int chunk = 8192;
                for (int off = 0; off < audio.length; off += chunk) {
                    if (keepGoing != null && !keepGoing.getAsBoolean()) break;
                    int n = Math.min(chunk, audio.length - off);
                    try {
                        line.write(audio, off, n);
                    } catch (IllegalStateException stopped) {
                        break;
                    }
                    frames += n / Math.max(1, target.getFrameSize());
                }
                try { line.drain(); line.stop(); } catch (IllegalStateException alreadyClosed) { }
            } finally {
                active = null;
                try { line.close(); } catch (Throwable ignored) { }
                if (in != source) in.close();
            }
            return frames;
        } finally {
            if (source != raw) source.close();
            raw.close();
        }
    }

    /**
     * Reads the audio faster or slower without touching the device format: 1.0 is untouched, 1.15 is over sooner and
     * higher. Sixteen-bit little-endian samples are interpolated; anything else is stepped a frame at a time rather
     * than byte by byte, which would turn a sample into noise.
     */
    static byte[] resample(byte[] in, AudioFormat format, double speed) {
        int fs = Math.max(1, format.getFrameSize());
        int total = in.length / fs;
        if (total == 0) return in;
        int outFrames = Math.max(1, (int) Math.round(total / speed));
        byte[] out = new byte[outFrames * fs];
        boolean pcm16 = format.getSampleSizeInBits() == 16
                && format.getEncoding() == AudioFormat.Encoding.PCM_SIGNED && !format.isBigEndian();
        for (int i = 0; i < outFrames; i++) {
            double pos = i * speed;
            int i0 = Math.min(total - 1, (int) Math.floor(pos));
            int i1 = Math.min(total - 1, i0 + 1);
            double frac = pos - i0;
            if (pcm16) {
                for (int c = 0; c + 1 < fs; c += 2) {
                    short a = (short) ((in[i0 * fs + c] & 0xff) | (in[i0 * fs + c + 1] << 8));
                    short b = (short) ((in[i1 * fs + c] & 0xff) | (in[i1 * fs + c + 1] << 8));
                    short v = (short) Math.round(a + (b - a) * frac);
                    out[i * fs + c] = (byte) (v & 0xff);
                    out[i * fs + c + 1] = (byte) ((v >> 8) & 0xff);
                }
            } else {
                System.arraycopy(in, i0 * fs, out, i * fs, fs);
            }
        }
        return out;
    }

    /** "PCM_SIGNED 24000.0 Hz, 16 bit, mono" - what a person can act on when playback fails. */
    public static String describe(AudioFormat f) {
        return f.getEncoding() + " " + f.getSampleRate() + " Hz, " + f.getSampleSizeInBits() + " bit, "
                + (f.getChannels() == 1 ? "mono" : f.getChannels() + " channels");
    }

    private static boolean same(AudioFormat a, AudioFormat b) {
        return a.getSampleRate() == b.getSampleRate() && a.getChannels() == b.getChannels()
                && a.getSampleSizeInBits() == b.getSampleSizeInBits() && a.getEncoding() == b.getEncoding()
                && a.isBigEndian() == b.isBigEndian();
    }

    private static SourceDataLine tryOpen(AudioFormat format) {
        String want = preferred;
        if (!want.isEmpty()) {
            Mixer.Info info = find(want);
            if (info == null) return null;
            try {
                Mixer mixer = AudioSystem.getMixer(info);
                SourceDataLine line = (SourceDataLine) mixer.getLine(new DataLine.Info(SourceDataLine.class, format));
                line.open(format);
                return line;
            } catch (Throwable t) {
                return null;
            }
        }
        try {
            SourceDataLine line = AudioSystem.getSourceDataLine(format);
            line.open(format);
            return line;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Every PCM format any mixer on this machine offers as a source line. */
    private static List<AudioFormat> supported() {
        List<AudioFormat> out = new ArrayList<AudioFormat>();
        String want = preferred;
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            if (!want.isEmpty() && !info.getName().equals(want) && !info.getName().contains(want)) continue;
            Mixer mixer;
            try {
                mixer = AudioSystem.getMixer(info);
            } catch (Throwable t) {
                continue;
            }
            for (Line.Info li : mixer.getSourceLineInfo()) {
                if (!(li instanceof DataLine.Info)) continue;
                if (!SourceDataLine.class.isAssignableFrom(li.getLineClass())) continue;
                for (AudioFormat f : ((DataLine.Info) li).getFormats()) {
                    if (f instanceof AudioFormat && !out.contains(f)) out.add(f);
                }
            }
        }
        return out;
    }

    /** Unused today, kept so a future caller can hand the stream somewhere other than the default device. */
    static AudioInputStream convert(AudioInputStream in, AudioFormat target) throws IOException {
        return AudioSystem.getAudioInputStream(target, in);
    }
}
