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

        private Outcome(boolean ok, boolean paused, boolean cancelled, String error, long bytes) {
            this.ok = ok;
            this.paused = paused;
            this.cancelled = cancelled;
            this.error = error;
            this.bytes = bytes;
        }

        static Outcome ok(long bytes) { return new Outcome(true, false, false, null, bytes); }
        static Outcome paused(long bytes) { return new Outcome(false, true, false, null, bytes); }
        static Outcome cancelled() { return new Outcome(false, false, true, null, 0); }
        static Outcome failed(String error) { return new Outcome(false, false, false, error, 0); }
    }

    private static final int BUFFER = 1 << 16;

    private Downloader() {}

    /** Downloads one file to {@code dest}, verifying size and SHA-256. A partial file is kept so a retry resumes. */
    public static Outcome fetch(ModelFile f, Path dest, Control ctl, Progress cb) {
        Path part = dest.resolveSibling(dest.getFileName().toString() + ".part");
        try {
            Files.createDirectories(dest.getParent());
            long have = Files.exists(part) ? Files.size(part) : 0;
            if (have > 0 && f.bytes > 0 && have > f.bytes) {
                Files.delete(part);
                have = 0;
            }
            if (have > 0 && f.bytes > 0 && have == f.bytes) {
                return finish(f, part, dest, cb);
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
                return finish(f, part, dest, cb);
            }
            if (code != 200 && code != 206) {
                return Outcome.failed("server answered HTTP " + code);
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
            return finish(f, part, dest, cb);
        } catch (Exception e) {
            Log.warn("download", f.name + ": " + e.getMessage());
            return Outcome.failed(e.getMessage() == null ? e.toString() : e.getMessage());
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
        return finish(f, part, dest, cb);
    }

    private static Outcome finish(ModelFile f, Path part, Path dest, Progress cb) throws IOException {
        long size = Files.size(part);
        if (f.bytes > 0 && size != f.bytes) {
            return Outcome.failed("size mismatch: got " + size + " bytes, expected " + f.bytes);
        }
        if (f.sha256 != null && !f.sha256.isEmpty()) {
            String actual = Util.sha256(part);
            if (!actual.equalsIgnoreCase(f.sha256)) {
                return Outcome.failed("checksum mismatch: got " + actual + ", expected " + f.sha256);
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
