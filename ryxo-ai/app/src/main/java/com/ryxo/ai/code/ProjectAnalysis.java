package com.ryxo.ai.code;

import com.ryxo.ai.core.I18n;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads a folder the user picked and says what is in it: how many files, of which kinds, how many lines, which
 * files are the biggest, and how many TODO and FIXME markers are waiting.
 *
 * <p>It reads. It does not build, run, upload or open anything it finds, and it never leaves the folder that was
 * chosen. Every limit it hits is reported instead of hidden, because a count that quietly stopped early is a lie
 * about the project.
 */
public final class ProjectAnalysis {

    /** How much of a folder is read before the analysis stops and says so. */
    public static final class Limits {
        public final int maxFiles;
        public final int maxDepth;
        public final long maxFileBytes;
        public final long maxBytesRead;

        public Limits(int maxFiles, int maxDepth, long maxFileBytes, long maxBytesRead) {
            this.maxFiles = maxFiles;
            this.maxDepth = maxDepth;
            this.maxFileBytes = maxFileBytes;
            this.maxBytesRead = maxBytesRead;
        }

        public static Limits defaults() {
            return new Limits(4000, 12, 512L * 1024L, 8L * 1024L * 1024L);
        }
    }

    /** What the folder turned out to hold. */
    public static final class Report {
        public final Path root;
        public final int files;
        public final int dirs;
        public final int read;
        public final int binary;
        public final int overLimit;
        public final long bytes;
        public final long lines;
        public final Map<String, Integer> byExtension;
        public final List<String> largest;
        public final Map<String, Integer> markers;
        public final List<String> ignored;
        public final boolean truncated;

        Report(Path root, int files, int dirs, int read, int binary, int overLimit, long bytes, long lines,
               Map<String, Integer> byExtension, List<String> largest, Map<String, Integer> markers,
               List<String> ignored, boolean truncated) {
            this.root = root;
            this.files = files;
            this.dirs = dirs;
            this.read = read;
            this.binary = binary;
            this.overLimit = overLimit;
            this.bytes = bytes;
            this.lines = lines;
            this.byExtension = byExtension;
            this.largest = largest;
            this.markers = markers;
            this.ignored = ignored;
            this.truncated = truncated;
        }

        /** The report as the page shows it, in the interface language. */
        public String text() {
            StringBuilder sb = new StringBuilder();
            sb.append(I18n.t("project.report.folder", "path", root == null ? "" : root.toString())).append('\n');
            sb.append(I18n.t("project.report.files", "files", String.valueOf(files), "read", String.valueOf(read),
                    "binary", String.valueOf(binary), "over", String.valueOf(overLimit))).append('\n');
            sb.append(I18n.t("project.report.folders", "dirs", String.valueOf(dirs),
                    "ignored", ignored.isEmpty() ? "-" : join(ignored))).append('\n');
            sb.append(I18n.t("project.report.size", "size", Util.humanBytes(bytes))).append('\n');
            sb.append(I18n.t("project.report.lines", "lines", String.valueOf(lines))).append('\n');
            sb.append(I18n.t("project.report.byExtension", "list", counts(byExtension))).append('\n');
            sb.append(I18n.t("project.report.largest", "list", largest.isEmpty() ? "-" : join(largest))).append('\n');
            sb.append(I18n.t("project.report.markers", "list", counts(markers)));
            if (truncated) sb.append('\n').append(I18n.t("project.report.truncated"));
            return sb.toString();
        }
    }

    private static final String[] IGNORED = {".git", ".svn", ".hg", "node_modules", "build", "target", "dist", "out",
            "bin", "obj", ".gradle", ".idea", "__pycache__", "venv", ".venv"};

    private static final String[] BINARY = {"png", "jpg", "jpeg", "gif", "webp", "ico", "bmp", "tif", "tiff", "pdf",
            "zip", "gz", "tar", "7z", "rar", "jar", "class", "exe", "dll", "so", "dylib", "bin", "gguf", "onnx",
            "mp3", "wav", "ogg", "mp4", "mov", "avi", "woff", "woff2", "ttf", "otf", "db", "sqlite"};

    private static final String[] MARKERS = {"TODO", "FIXME", "HACK", "XXX"};

    private ProjectAnalysis() { }

    public static Report analyse(Path root, Limits limits) {
        Limits l = limits == null ? Limits.defaults() : limits;
        final Path start = root == null ? null : root.toAbsolutePath().normalize();
        final int[] counts = new int[5];   // files, dirs, read, binary, overLimit
        final long[] totals = new long[2]; // bytes, lines
        final long[] readBytes = new long[1];
        final boolean[] truncated = new boolean[1];
        final Map<String, Integer> byExtension = new LinkedHashMap<String, Integer>();
        final Map<String, Integer> markers = new LinkedHashMap<String, Integer>();
        for (String m : MARKERS) markers.put(m, Integer.valueOf(0));
        final List<String> ignored = new ArrayList<String>();
        final List<long[]> sizes = new ArrayList<long[]>();
        final List<String> sizePaths = new ArrayList<String>();
        if (start == null || !Files.isDirectory(start)) {
            return new Report(start, 0, 0, 0, 0, 0, 0L, 0L, byExtension, new ArrayList<String>(), markers, ignored,
                    false);
        }
        try {
            Files.walkFileTree(start, EnumSet.noneOf(java.nio.file.FileVisitOption.class), l.maxDepth,
                    new SimpleFileVisitor<Path>() {
                        @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                            if (dir.equals(start)) {
                                counts[1]++;
                                return FileVisitResult.CONTINUE;
                            }
                            String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
                            if (isIgnored(name)) {
                                if (!ignored.contains(name)) ignored.add(name);
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                            counts[1]++;
                            return FileVisitResult.CONTINUE;
                        }

                        @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (counts[0] >= l.maxFiles) {
                                truncated[0] = true;
                                return FileVisitResult.CONTINUE;
                            }
                            counts[0]++;
                            long size = attrs.size();
                            totals[0] += size;
                            String ext = extension(file);
                            Integer had = byExtension.get(ext);
                            byExtension.put(ext, Integer.valueOf(had == null ? 1 : had.intValue() + 1));
                            remember(sizePaths, sizes, start, file, size);
                            if (isBinary(ext)) {
                                counts[3]++;
                                return FileVisitResult.CONTINUE;
                            }
                            if (size > l.maxFileBytes || readBytes[0] + size > l.maxBytesRead) {
                                counts[4]++;
                                remember(sizePaths, sizes, start, file, size);
                                return FileVisitResult.CONTINUE;
                            }
                            String text;
                            try {
                                text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                            } catch (IOException e) {
                                counts[4]++;
                                return FileVisitResult.CONTINUE;
                            }
                            counts[2]++;
                            readBytes[0] += size;
                            int lines = 0;
                            for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') lines++;
                            // A file that ends with a line break has no empty line after it: the count is of lines
                            // that hold something, not of the breaks between them.
                            if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') lines++;
                            totals[1] += lines;
                            for (String m : MARKERS) {
                                int at = 0;
                                while ((at = text.indexOf(m, at)) >= 0) {
                                    markers.put(m, Integer.valueOf(markers.get(m).intValue() + 1));
                                    at += m.length();
                                }
                            }
                            return FileVisitResult.CONTINUE;
                        }

                        @Override public FileVisitResult visitFileFailed(Path file, IOException e) {
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException e) {
            truncated[0] = true;
        }
        List<String> largest = largest(start, sizes, sizePaths);
        return new Report(start, counts[0], counts[1], counts[2], counts[3], counts[4], totals[0], totals[1],
                byExtension, largest, markers, ignored, truncated[0]);
    }

    /** The five biggest files, biggest first, as "path (size)". */
    private static List<String> largest(Path root, List<long[]> sizes, List<String> paths) {
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < sizes.size(); i++) order.add(Integer.valueOf(i));
        Collections.sort(order, new Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) {
                int bySize = Long.compare(sizes.get(b.intValue())[0], sizes.get(a.intValue())[0]);
                return bySize != 0 ? bySize : paths.get(a.intValue()).compareTo(paths.get(b.intValue()));
            }
        });
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < order.size() && i < 5; i++) {
            int k = order.get(i).intValue();
            out.add(paths.get(k) + " (" + Util.humanBytes(sizes.get(k)[0]) + ")");
        }
        return out;
    }

    private static void remember(List<String> paths, List<long[]> sizes, Path root, Path file, long size) {
        Path rel;
        try {
            rel = root.relativize(file);
        } catch (IllegalArgumentException e) {
            rel = file;
        }
        paths.add(rel.toString().replace('\\', '/'));
        sizes.add(new long[]{size});
    }

    private static String extension(Path file) {
        String name = file.getFileName() == null ? "" : file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return I18n.t("project.noExtension");
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean isIgnored(String name) {
        for (String i : IGNORED) if (i.equalsIgnoreCase(name)) return true;
        return false;
    }

    private static boolean isBinary(String extension) {
        for (String b : BINARY) if (b.equals(extension)) return true;
        return false;
    }

    /** "java 40, py 12", biggest count first and the name breaking a tie. */
    private static String counts(Map<String, Integer> map) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<Map.Entry<String, Integer>>(map.entrySet());
        Collections.sort(entries, new Comparator<Map.Entry<String, Integer>>() {
            @Override public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                int byCount = b.getValue().intValue() - a.getValue().intValue();
                return byCount != 0 ? byCount : a.getKey().compareTo(b.getKey());
            }
        });
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (Map.Entry<String, Integer> e : entries) {
            if (e.getValue().intValue() == 0) continue;
            if (shown == 12) {
                sb.append(", ...");
                break;
            }
            if (shown > 0) sb.append(", ");
            sb.append(e.getKey()).append(' ').append(e.getValue().intValue());
            shown++;
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    private static String join(List<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String v : values) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(v);
        }
        return sb.toString();
    }
}
