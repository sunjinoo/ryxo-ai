package com.ryxo.ai.voice;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * N-006: transcribe an audio file that is already on the disk.
 *
 * <p>Real local processing: the file is read, converted to the 16 kHz mono WAV the recogniser needs when it is not
 * already in that shape, and the recogniser's own text is returned. Nothing is invented, nothing is uploaded, and
 * when no recogniser or no converter is installed the result says which one is missing instead of guessing.
 */
public final class AudioFileTranscriber {

    /** What came out of one file: the text, or why there is none. */
    public static final class Result {
        public final boolean ok;
        public final String text;
        public final String why;
        public final String mechanism;
        public final String format;
        public final boolean converted;

        Result(boolean ok, String text, String why, String mechanism, String format, boolean converted) {
            this.ok = ok;
            this.text = text;
            this.why = why;
            this.mechanism = mechanism;
            this.format = format;
            this.converted = converted;
        }

        /** One line for the interface: the text, or the reason in plain words. */
        public String summary() {
            if (ok) return text;
            return why + (mechanism == null || mechanism.isEmpty() ? "" : " (" + mechanism + ")");
        }
    }

    private AudioFileTranscriber() { }

    public static boolean looksLikeWav(Path p) {
        try (InputStream in = Files.newInputStream(p)) {
            byte[] h = in.readNBytes(12);
            return h.length == 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                    && h[8] == 'W' && h[9] == 'A' && h[10] == 'V' && h[11] == 'E';
        } catch (IOException e) {
            return false;
        }
    }

    /** Reads the sample rate, channels and bit depth out of a WAV header. Empty when the file is not a WAV. */
    public static String describeFormat(Path p) {
        try (InputStream in = Files.newInputStream(p)) {
            byte[] b = in.readNBytes(4096);
            for (int i = 0; i + 24 < b.length; i++) {
                if (b[i] == 'f' && b[i + 1] == 'm' && b[i + 2] == 't' && b[i + 3] == ' ') {
                    int channels = le16(b, i + 10);
                    long rate = le32(b, i + 12);
                    int bits = le16(b, i + 22);
                    return rate + " Hz, " + (channels == 1 ? "mono" : channels + " channels") + ", " + bits + " bit";
                }
            }
            return "";
        } catch (IOException e) {
            return "";
        }
    }

    private static int le16(byte[] b, int i) {
        return (b[i] & 0xff) | ((b[i + 1] & 0xff) << 8);
    }

    private static long le32(byte[] b, int i) {
        return (b[i] & 0xffL) | ((b[i + 1] & 0xffL) << 8) | ((b[i + 2] & 0xffL) << 16) | ((b[i + 3] & 0xffL) << 24);
    }

    /** True when the recogniser would have to be fed something other than what is on the disk. */
    public static boolean needsConversion(Path p) {
        if (!looksLikeWav(p)) return true;
        String f = describeFormat(p);
        return !(f.startsWith("16000 Hz") && f.contains("mono") && f.contains("16 bit"));
    }

    /** ffmpeg, when it is installed, is the converter: it reads anything and writes the shape whisper wants. */
    public static String ffmpeg() {
        String env = System.getenv("RYXO_AI_FFMPEG");
        if (env != null && !env.isBlank() && Files.isExecutable(Paths.get(env))) return env;
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String dir : path.split(File.pathSeparator)) {
            Path candidate = Paths.get(dir, "ffmpeg");
            if (Files.isExecutable(candidate)) return candidate.toString();
        }
        return null;
    }

    /** Converts any file ffmpeg can read into a temporary 16 kHz mono WAV. The caller deletes it. */
    private static Path convert(Path file, String ffmpeg) throws IOException, InterruptedException {
        Path out = Files.createTempFile("ryxo-audio-", ".wav");
        List<String> cmd = new ArrayList<String>();
        cmd.add(ffmpeg);
        cmd.add("-y");
        cmd.add("-i");
        cmd.add(file.toString());
        cmd.add("-ar");
        cmd.add("16000");
        cmd.add("-ac");
        cmd.add("1");
        cmd.add("-c:a");
        cmd.add("pcm_s16le");
        cmd.add(out.toString());
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String log = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(300, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            Files.deleteIfExists(out);
            throw new IOException("ffmpeg did not finish in five minutes");
        }
        if (p.exitValue() != 0 || !Files.exists(out) || Files.size(out) == 0) {
            Files.deleteIfExists(out);
            throw new IOException("ffmpeg could not read this file: " + lastLine(log));
        }
        return out;
    }

    private static String lastLine(String log) {
        String[] lines = log.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            if (!lines[i].isBlank()) return lines[i].trim();
        }
        return "no message";
    }

    /**
     * Transcribes one file. A file that is already 16 kHz mono 16-bit WAV goes straight to the recogniser; anything
     * else is converted first when ffmpeg is present.
     */
    public static Result transcribe(Path file, String language, RecognitionEngine engine) {
        String mechanism = engine == null ? "no recogniser" : engine.mechanism();
        if (file == null || !Files.isRegularFile(file)) {
            return new Result(false, "", "no such audio file: " + file, mechanism, "", false);
        }
        String format = describeFormat(file);
        Path wav = file;
        Path temp = null;
        boolean converted = false;
        try {
            if (needsConversion(file)) {
                String ffmpeg = ffmpeg();
                if (ffmpeg == null) {
                    return new Result(false, "", "this file is " + (format.isEmpty() ? "not a WAV" : format)
                            + ", and turning it into the 16 kHz mono WAV the recogniser needs requires ffmpeg,"
                            + " which is not installed", mechanism, format, false);
                }
                temp = convert(file, ffmpeg);
                wav = temp;
                converted = true;
            }
            if (engine == null || !engine.available()) {
                return new Result(false, "", engine == null ? "no recogniser" : engine.reason(), mechanism, format, converted);
            }
            String text = engine.transcribe(wav, language);
            return new Result(true, text == null ? "" : text.trim(), "", mechanism, format, converted);
        } catch (Exception e) {
            return new Result(false, "", e.getMessage() == null ? e.toString() : e.getMessage(), mechanism, format, converted);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) { }
            }
        }
    }
}
