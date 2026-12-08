package com.ryxo.ai.engine;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Extracts the archives the runtime components ship as, refusing any entry that would escape the target folder. */
public final class Archives {

    private Archives() {}

    public static void extract(Path archive, Path destDir) throws IOException {
        Files.createDirectories(destDir);
        String name = archive.getFileName().toString().toLowerCase();
        if (name.endsWith(".zip")) extractZip(archive, destDir);
        else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) extractTarGz(archive, destDir);
        else if (name.endsWith(".tar")) extractTar(Files.newInputStream(archive), destDir);
        else throw new IOException("unsupported archive type: " + name);
    }

    private static void extractZip(Path archive, Path destDir) throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                Path target = safe(destDir, e.getName());
                if (e.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void extractTarGz(Path archive, Path destDir) throws IOException {
        try (InputStream in = new GZIPInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
            extractTar(in, destDir);
        }
    }

    private static void extractTar(InputStream raw, Path destDir) throws IOException {
        InputStream in = new BufferedInputStream(raw);
        byte[] header = new byte[512];
        String longName = null;
        while (true) {
            int read = readFully(in, header);
            if (read == 0) break;
            if (read < 512) throw new IOException("truncated tar header");
            boolean empty = true;
            for (byte b : header) if (b != 0) { empty = false; break; }
            if (empty) break;
            String name = cstr(header, 0, 100);
            long size = octal(header, 124, 12);
            char type = (char) header[156];
            String prefix = cstr(header, 345, 155);
            if (prefix != null && !prefix.isEmpty()) name = prefix + "/" + name;
            if (type == 'L') {
                byte[] data = new byte[(int) size];
                readFully(in, data);
                longName = cstr(data, 0, data.length);
                skipPadding(in, size);
                continue;
            }
            if (type == 'x' || type == 'g') {
                skipExact(in, size);
                skipPadding(in, size);
                continue;
            }
            if (longName != null) {
                name = longName;
                longName = null;
            }
            Path target = safe(destDir, name);
            if (type == '2' || type == '1') {
                // symlink or hard link: the runtime archives ship their versioned libraries behind these
                String link = cstr(header, 157, 100);
                Path resolved = target.getParent().resolve(link).normalize();
                if (!resolved.startsWith(destDir.normalize())) {
                    throw new IOException("archive link escapes the target folder: " + name + " -> " + link);
                }
                Files.createDirectories(target.getParent());
                Files.deleteIfExists(target);
                if (type == '2') {
                    Files.createSymbolicLink(target, java.nio.file.Paths.get(link));
                } else {
                    if (!Files.exists(resolved)) throw new IOException("hard link target missing: " + link);
                    Files.createLink(target, resolved);
                }
            } else if (type == '5' || name.endsWith("/")) {
                Files.createDirectories(target);
            } else if (type == '0' || type == 0) {
                Files.createDirectories(target.getParent());
                try (java.io.OutputStream out = Files.newOutputStream(target)) {
                    copyExact(in, out, size);
                }
            } else {
                skipExact(in, size);
            }
            skipPadding(in, size);
        }
    }

    private static Path safe(Path destDir, String entryName) throws IOException {
        Path target = destDir.resolve(entryName).normalize();
        if (!target.startsWith(destDir.normalize())) {
            throw new IOException("archive entry escapes the target folder: " + entryName);
        }
        return target;
    }

    private static String cstr(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        return new String(b, off, end - off, StandardCharsets.UTF_8).trim();
    }

    private static long octal(byte[] b, int off, int len) {
        if ((b[off] & 0x80) != 0) {
            long v = b[off] & 0x7f;
            for (int i = off + 1; i < off + len; i++) v = (v << 8) | (b[i] & 0xff);
            return v;
        }
        String s = cstr(b, off, len).trim();
        if (s.isEmpty()) return 0;
        try { return Long.parseLong(s, 8); } catch (NumberFormatException e) { return 0; }
    }

    private static int readFully(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static void skipExact(InputStream in, long size) throws IOException {
        long left = size;
        byte[] buf = new byte[8192];
        while (left > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (n < 0) return;
            left -= n;
        }
    }

    private static void copyExact(InputStream in, java.io.OutputStream out, long size) throws IOException {
        long left = size;
        byte[] buf = new byte[8192];
        while (left > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (n < 0) return;
            out.write(buf, 0, n);
            left -= n;
        }
    }

    private static void skipPadding(InputStream in, long size) throws IOException {
        long pad = (512 - (size % 512)) % 512;
        skipExact(in, pad);
    }
}
