package com.ryxo.ai.voice;

import com.ryxo.ai.core.Log;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The microphone, through the Java sound API. Recording always ends on its own: after the user stops speaking, or at
 * the maximum length. The interface shows that the microphone is open for exactly as long as it is.
 */
public final class Microphone {

    public static final float SAMPLE_RATE = 16000f;

    public static final class Device {
        public final String name;
        public final Mixer.Info info;

        Device(String name, Mixer.Info info) {
            this.name = name;
            this.info = info;
        }
    }

    private volatile TargetDataLine line;
    private volatile boolean recording;

    public static List<Device> devices() {
        List<Device> out = new ArrayList<Device>();
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            Mixer mixer = AudioSystem.getMixer(info);
            if (mixer.getTargetLineInfo().length > 0) out.add(new Device(info.getName(), info));
        }
        return out;
    }

    public boolean recording() { return recording; }

    /**
     * Records until silence follows speech, or the maximum length. Returns the WAV file, or null when nothing was
     * captured at all.
     */
    public Path record(Path target, int maxSeconds, String deviceName) throws IOException {
        AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
        Mixer mixer = null;
        if (deviceName != null && !deviceName.isEmpty()) {
            for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
                if (mi.getName().equals(deviceName)) {
                    mixer = AudioSystem.getMixer(mi);
                    break;
                }
            }
        }
        try {
            if (mixer != null && mixer.isLineSupported(info)) {
                line = (TargetDataLine) mixer.getLine(info);
            } else {
                line = (TargetDataLine) AudioSystem.getLine(info);
            }
            line.open(format);
        } catch (Exception e) {
            throw new IOException("the microphone could not be opened: " + e.getMessage());
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[3200];
        recording = true;
        line.start();
        long start = System.currentTimeMillis();
        long lastVoice = 0;
        boolean heardVoice = false;
        try {
            while (recording) {
                int n = line.read(chunk, 0, chunk.length);
                if (n <= 0) continue;
                buffer.write(chunk, 0, n);
                double level = rms(chunk, n);
                long now = System.currentTimeMillis();
                if (level > 0.015) {
                    heardVoice = true;
                    lastVoice = now;
                }
                if (heardVoice && now - lastVoice > 900) break;
                if (now - start > maxSeconds * 1000L) break;
            }
        } finally {
            line.stop();
            line.close();
            recording = false;
        }
        byte[] pcm = buffer.toByteArray();
        if (pcm.length < 3200) {
            Log.info("voice", "nothing captured");
            return null;
        }
        AudioInputStream stream = new AudioInputStream(new ByteArrayInputStream(pcm), format, pcm.length / 2);
        AudioSystem.write(stream, AudioFileFormat.Type.WAVE, target.toFile());
        stream.close();
        return target;
    }

    private static double rms(byte[] data, int length) {
        long sum = 0;
        int samples = length / 2;
        for (int i = 0; i + 1 < length; i += 2) {
            short s = (short) ((data[i] & 0xff) | (data[i + 1] << 8));
            sum += (long) s * s;
        }
        return samples == 0 ? 0 : Math.sqrt((double) sum / samples) / 32768.0;
    }

    public void stop() { recording = false; }
}
