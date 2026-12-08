package com.ryxo.ai.models;

import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;

/** Downloads model files with resume, pause, cancel and a full SHA-256 check before anything is installed. */
public final class Downloader {

    public interface Progress {
        void update(String fileName, long done, long total, long speedBps);
    }

    public static final class Control {
        private volatile boolean paused;
        private volatile boolean cancelled;

        public void pause() { paused = true; }
        public void unpause() { paused = false; }
        public void cancel() { cancelled = true; }
        public boolean paused() { return paused; }
        public boolean cancelled() { return cancelled; }
    }

    public static final class Outcome {
        public final boolean ok;
        public final boolean paused;
        public final boolean cancelled;
        public final String error;
        public final long bytes;
        /** True when the same request could reasonably work again: a dropped connection, a busy server, a short read. */
        public final boolean retry;

        private Outcome(boolean ok, boolean paused, boolean cancelled, String error, long bytes, boolean retry) {
            this.ok = ok;
            this.paused = paused;
            this.cancelled = cancelled;
            this.error = error;
            this.bytes = bytes;
            this.retry = retry;
        }

        static Outcome ok(long bytes) { return new Outcome(true, false, false, null, bytes, false); }
        static Outcome paused(long bytes) { return new Outcome(false, true, false, null, bytes, false); }
        static Outcome cancelled() { return new Outcome(false, false, true, null, 0, false); }
        static Outcome failed(String error) { return new Outcome(false, false, false, error, 0, false); }
        /** A failure worth another try: the file stays on disk, so the next attempt continues where this one stopped. */
        static Outcome retryLater(String error) { return new Outcome(false, false, false, error, 0, true); }
    }

    private static final int BUFFER = 1 << 16;
    /** How many times one file is tried before the step is called failed. */
    public static final int MAX_ATTEMPTS = 4;
    private static final long BASE_BACKOFF_MS = 700;
    private static final long MAX_BACKOFF_MS = 8000;

    private Downloader() {}

    /** Downloads one file to {@code dest}, verifying size and SHA-256. A partial file is kept so a retry resumes. */
    public static Outcome fetch(ModelFile f, Path dest, Control ctl, Progress cb) {
        return fetch(f, dest, ctl, cb, MAX_ATTEMPTS, true);
    }

    /**
     * The same download with the attempt budget spelled out. A connection that drops at 4 GB of 5 GB is the normal way
     * a large file fails on a real connection, so every failure that could pass on a second try is retried with a
     * growing wait, and because the partial file is kept the retry asks the server for the rest instead of the whole
     * file again. Cancelling is never retried: the owner said stop.
     */
    public static Outcome fetch(ModelFile f, Path dest, Control ctl, Progress cb, int attempts, boolean wait) {
        Outcome last = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            last = attempt(f, dest, ctl, cb);
            if (last.ok || last.cancelled || last.paused || !last.retry) return last;
            if (attempt == attempts) break;
            long have = 0;
            Path part = dest.resolveSibling(dest.getFileName().toString() + ".part");
            try { have = Files.exists(part) ? Files.size(part) : 0; } catch (IOException ignored) { }
            Log.warn("download", f.name + ": attempt " + attempt + " of " + attempts + " failed (" + last.error
                    + ") with " + have + " bytes kept, retrying");
            if (wait && !pause(backoffMillis(attempt), ctl)) return Outcome.cancelled();
        }
        return last;
    }

    /** How long to wait before the next attempt: 700 ms, 1.4 s, 2.8 s, then held at 8 s. */
    static long backoffMillis(int attempt) {
        return Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS << Math.min(4, Math.max(0, attempt - 1)));
    }

    /** Waits, but gives up the moment the owner cancels rather than sleeping through it. */
    private static boolean pause(long ms, Control ctl) {
        long end = System.currentTimeMillis() + ms;
        while (true) {
            if (ctl != null && ctl.cancelled()) return false;
            long left = end - System.currentTimeMillis();
            if (left <= 0) return true;
            try { Thread.sleep(Math.min(100, left)); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
        }
    }

    /** One attempt. Leaves the partial file in place on a transient failure so the next attempt can resume. */
    private static Outcome attempt(ModelFile f, Path dest, Control ctl, Progress cb) {
        Path part = dest.resolveSibling(dest.getFileName().toString() + ".part");
        try {
            Files.createDirectories(dest.getParent());
            long have = Files.exists(part) ? Files.size(part) : 0;
            if (have > 0 && f.bytes > 0 && have > f.bytes) {
                Files.delete(part);
                have = 0;
            }
            if (have > 0 && f.bytes > 0 && have == f.bytes) {
                return finish(f, part, dest, cb, true);
            }
            if (f.url.startsWith("file:")) {
                return copyLocal(f, Paths.get(java.net.URI.create(f.url)), part, dest, ctl, cb);
            }
            HttpURLConnection conn = (HttpURLConnection) new URL(f.url).openConnection();
            conn.setRequestProperty("User-Agent", "RYXO-AI/1.0 (+local model manager)");
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            if (have > 0) conn.setRequestProperty("Range", "bytes=" + have + "-");
            int code = conn.getResponseCode();
            if (code == 416) {
                return finish(f, part, dest, cb, true);
            }
            if (code != 200 && code != 206) {
                // A busy or briefly broken server is worth another try; a 404 or 403 is not.
                boolean again = code >= 500 || code == 429 || code == 408;
                return again ? Outcome.retryLater("server answered HTTP " + code)
                        : Outcome.failed("server answered HTTP " + code);
            }
            boolean append = have > 0 && code == 206;
            long total = f.bytes > 0 ? f.bytes : conn.getContentLengthLong() + (append ? have : 0);
            long done = append ? have : 0;
            long startBytes = done;
            long startTime = System.currentTimeMillis();
            long lastReport = 0;
            java.nio.file.OpenOption[] opts = append
                    ? new java.nio.file.OpenOption[]{java.nio.file.StandardOpenOption.APPEND}
                    : new java.nio.file.OpenOption[]{java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.TRUNCATE_EXISTING};
            try (InputStream in = conn.getInputStream(); OutputStream out = Files.newOutputStream(part, opts)) {
                byte[] buf = new byte[BUFFER];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (ctl != null && ctl.cancelled()) {
                        out.close();
                        Files.deleteIfExists(part);
                        return Outcome.cancelled();
                    }
                    if (ctl != null && ctl.paused()) {
                        out.flush();
                        return Outcome.paused(done);
                    }
                    out.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (cb != null && now - lastReport > 250) {
                        lastReport = now;
                        long elapsed = Math.max(1, now - startTime);
                        long speed = (done - startBytes) * 1000L / elapsed;
                        cb.update(f.name, done, total, speed);
                    }
                }
            }
            if (cb != null) cb.update(f.name, done, total, 0);
            return finish(f, part, dest, cb, true);
        } catch (Exception e) {
            Log.warn("download", f.name + ": " + e.getMessage());
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            return Outcome.retryLater(msg);
        }
    }

    private static Outcome copyLocal(ModelFile f, Path src, Path part, Path dest, Control ctl, Progress cb) throws IOException {
        long have = Files.exists(part) ? Files.size(part) : 0;
        try (InputStream in = Files.newInputStream(src);
             OutputStream out = Files.newOutputStream(part, java.nio.file.StandardOpenOption.CREATE,
                     java.nio.file.StandardOpenOption.APPEND)) {
            in.skip(have);
            byte[] buf = new byte[BUFFER];
            long done = have;
            int n;
            while ((n = in.read(buf)) > 0) {
                if (ctl != null && ctl.cancelled()) {
                    out.close();
                    Files.deleteIfExists(part);
                    return Outcome.cancelled();
                }
                if (ctl != null && ctl.paused()) {
                    out.flush();
                    return Outcome.paused(done);
                }
                out.write(buf, 0, n);
                done += n;
                if (cb != null) cb.update(f.name, done, Files.size(src), 0);
            }
        }
        return finish(f, part, dest, cb, false);
    }

    private static Outcome finish(ModelFile f, Path part, Path dest, Progress cb, boolean retryable) throws IOException {
        long size = Files.size(part);
        if (f.bytes > 0 && size != f.bytes) {
            // A short file means the body ended early, which a resume can finish. A long one means the server sent
            // something else, so the file is thrown away rather than appended to.
            if (size > f.bytes) Files.deleteIfExists(part);
            String msg = "size mismatch: got " + size + " bytes, expected " + f.bytes;
            return retryable ? Outcome.retryLater(msg) : Outcome.failed(msg);
        }
        if (f.sha256 != null && !f.sha256.isEmpty()) {
            String actual = Util.sha256(part);
            if (!actual.equalsIgnoreCase(f.sha256)) {
                // The bytes are all here and they are the wrong bytes, so resuming would only keep them wrong.
                Files.deleteIfExists(part);
                String msg = "checksum mismatch: got " + actual + ", expected " + f.sha256;
                return retryable ? Outcome.retryLater(msg) : Outcome.failed(msg);
            }
        }
        Files.move(part, dest, StandardCopyOption.REPLACE_EXISTING);
        if (cb != null) cb.update(f.name, size, size, 0);
        return Outcome.ok(size);
    }

    /** Streaming SHA-256 with a progress callback, used by the verify action. */
    public static String hashWithProgress(Path file, Progress cb) throws IOException {
        MessageDigest md = Util.sha256Digest();
        long total = Files.size(file);
        long done = 0;
        long start = System.currentTimeMillis();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[BUFFER];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
                done += n;
                if (cb != null) {
                    long elapsed = Math.max(1, System.currentTimeMillis() - start);
                    cb.update(file.getFileName().toString(), done, total, done * 1000L / elapsed);
                }
            }
        }
        return Util.hex(md.digest());
    }
}
