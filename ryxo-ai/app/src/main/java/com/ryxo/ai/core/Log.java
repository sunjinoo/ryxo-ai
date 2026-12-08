package com.ryxo.ai.core;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** File log with rotation plus a small in-memory feed the interface can show. */
public final class Log {
    private static final int RING = 500;
    private static final long MAX_BYTES = 4L * 1024 * 1024;
    private static final Deque<String> ring = new ArrayDeque<String>();
    private static Path file;
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private Log() {}

    public static synchronized void init(Path logDir) {
        try {
            Files.createDirectories(logDir);
            file = logDir.resolve("ryxo-ai.log");
            if (Files.exists(file) && Files.size(file) > MAX_BYTES) {
                Path old = logDir.resolve("ryxo-ai.1.log");
                Files.deleteIfExists(old);
                Files.move(file, old);
            }
        } catch (IOException e) {
            file = null;
        }
    }

    public static void info(String tag, String msg) { write("INFO", tag, msg, null); }
    public static void warn(String tag, String msg) { write("WARN", tag, msg, null); }
    public static void error(String tag, String msg, Throwable t) { write("ERROR", tag, msg, t); }

    private static synchronized void write(String level, String tag, String msg, Throwable t) {
        String line = TS.format(LocalDateTime.now()) + " " + level + " [" + tag + "] " + msg;
        if (t != null) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            line = line + "\n" + sw.toString().trim();
        }
        ring.addLast(line);
        while (ring.size() > RING) ring.removeFirst();
        if (file != null) {
            try {
                Files.write(file, (line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ignored) { }
        }
        if ("ERROR".equals(level)) System.err.println(line);
    }

    public static synchronized List<String> recent(int n) {
        List<String> out = new ArrayList<String>(ring);
        if (out.size() <= n) return out;
        return new ArrayList<String>(out.subList(out.size() - n, out.size()));
    }

    public static Path file() { return file; }
}
