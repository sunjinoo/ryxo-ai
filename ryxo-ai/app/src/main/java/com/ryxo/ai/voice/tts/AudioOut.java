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
        PLAYS.incrementAndGet();
        AudioInputStream source = AudioSystem.getAudioInputStream(wav.toFile());
        try {
            AudioFormat base = source.getFormat();
            AudioFormat target = openFormat(base);
            if (target == null) {
                throw new LineUnavailableException("no output device will play " + describe(base)
                        + "; the machine reports " + AudioSystem.getMixerInfo().length + " audio mixer(s)");
            }
            SourceDataLine line = tryOpen(target);
            if (line == null) throw new LineUnavailableException("the output device refused " + describe(target));
            AudioInputStream in = same(base, target) ? source : AudioSystem.getAudioInputStream(target, source);
            long frames = 0;
            active = line;
            try {
                line.start();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer, 0, buffer.length)) > 0) {
                    if (keepGoing != null && !keepGoing.getAsBoolean()) break;
                    try {
                        line.write(buffer, 0, n);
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
            source.close();
        }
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
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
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
