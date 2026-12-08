package com.ryxo.ai.hw;

import com.ryxo.ai.core.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** What this machine actually reports. Anything the platform will not tell us is reported as unknown, never guessed. */
public final class HardwareProbe {

    public static final class Info {
        public final String os;
        public final String osVersion;
        public final String arch;
        public final String cpuName;
        public final int cores;
        public final long ramTotalMb;
        public final long ramAvailableMb;
        public final long diskFreeBytes;
        public final String diskPath;
        public final String gpu;
        public final Long vramMb;
        public final boolean batteryPresent;

        Info(String os, String osVersion, String arch, String cpuName, int cores, long ramTotalMb,
             long ramAvailableMb, long diskFreeBytes, String diskPath, String gpu, Long vramMb, boolean battery) {
            this.os = os;
            this.osVersion = osVersion;
            this.arch = arch;
            this.cpuName = cpuName;
            this.cores = cores;
            this.ramTotalMb = ramTotalMb;
            this.ramAvailableMb = ramAvailableMb;
            this.diskFreeBytes = diskFreeBytes;
            this.diskPath = diskPath;
            this.gpu = gpu;
            this.vramMb = vramMb;
            this.batteryPresent = battery;
        }

        public String osLabel() {
            return os + " " + osVersion + " (" + arch + ")";
        }

        public String ramLabel() {
            if (ramTotalMb <= 0) return "unknown";
            return ramTotalMb + " MB total, " + ramAvailableMb + " MB available";
        }

        public String vramLabel() {
            return vramMb == null ? "not detectable" : vramMb + " MB";
        }
    }

    private HardwareProbe() {}

    public static Info probe(Path diskPath) {
        String os = System.getProperty("os.name", "unknown");
        String osVersion = System.getProperty("os.version", "");
        String arch = System.getProperty("os.arch", "unknown");
        int cores = Runtime.getRuntime().availableProcessors();
        String cpu = "unknown";
        long ramTotal = 0;
        long ramAvail = 0;
        String gpu = "not detected";
        Long vram = null;
        boolean battery = false;

        if (isLinux()) {
            cpu = cpuNameLinux();
            long[] mem = memInfoLinux();
            ramTotal = mem[0];
            ramAvail = mem[1];
            String[] g = gpuLinux();
            gpu = g[0];
            if (!"none".equals(g[1])) {
                try { vram = Long.parseLong(g[1]); } catch (NumberFormatException ignored) { }
            }
            battery = Files.exists(Paths.get("/sys/class/power_supply"));
        } else if (isWindows()) {
            cpu = System.getenv().getOrDefault("PROCESSOR_IDENTIFIER", "unknown");
            ramTotal = -1;
            ramAvail = -1;
            gpu = "not detectable without a platform query";
        }

        long free = 0;
        String diskLabel = diskPath == null ? "unknown" : diskPath.toString();
        try {
            Path p = diskPath;
            while (p != null && !Files.exists(p)) p = p.getParent();
            if (p == null) p = Paths.get(System.getProperty("user.home", "."));
            FileStore store = Files.getFileStore(p);
            free = store.getUsableSpace();
        } catch (IOException e) {
            Log.warn("hardware", "disk space unavailable: " + e.getMessage());
        }
        return new Info(os, osVersion, arch, cpu, cores, ramTotal, ramAvail, free, diskLabel, gpu, vram, battery);
    }

    public static boolean isLinux() { return System.getProperty("os.name", "").toLowerCase().contains("linux"); }

    public static boolean isWindows() { return System.getProperty("os.name", "").toLowerCase().contains("win"); }

    public static boolean isMac() { return System.getProperty("os.name", "").toLowerCase().contains("mac"); }

    private static String cpuNameLinux() {
        try {
            for (String line : Files.readAllLines(Paths.get("/proc/cpuinfo"), StandardCharsets.UTF_8)) {
                if (line.startsWith("model name")) {
                    int c = line.indexOf(':');
                    if (c > 0) return line.substring(c + 1).trim();
                }
            }
        } catch (IOException ignored) { }
        return "unknown";
    }

    /** [totalMb, availableMb] from /proc/meminfo; 0 when unavailable. */
    private static long[] memInfoLinux() {
        long total = 0, avail = 0;
        try {
            for (String line : Files.readAllLines(Paths.get("/proc/meminfo"), StandardCharsets.UTF_8)) {
                if (line.startsWith("MemTotal:")) total = parseKb(line);
                else if (line.startsWith("MemAvailable:")) avail = parseKb(line);
            }
        } catch (IOException ignored) { }
        return new long[]{total, avail};
    }

    private static long parseKb(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length < 2) return 0;
        try { return Long.parseLong(parts[1]) / 1024; } catch (NumberFormatException e) { return 0; }
    }

    /** [description, vramMbOrNone] from /sys/class/drm and optional lspci. */
    private static String[] gpuLinux() {
        List<String> cards = new ArrayList<String>();
        Long vram = null;
        try {
            Path drm = Paths.get("/sys/class/drm");
            if (Files.isDirectory(drm)) {
                try (var stream = Files.list(drm)) {
                    for (Path p : (Iterable<Path>) stream::iterator) {
                        String n = p.getFileName().toString();
                        if (!n.matches("card\\d+")) continue;
                        Path vendorFile = p.resolve("device/vendor");
                        Path deviceFile = p.resolve("device/device");
                        Path vramFile = p.resolve("device/mem_info_vram_total");
                        String vendor = Files.exists(vendorFile) ? Files.readString(vendorFile).trim() : "?";
                        String device = Files.exists(deviceFile) ? Files.readString(deviceFile).trim() : "?";
                        if (Files.exists(vramFile)) {
                            try { vram = Long.parseLong(Files.readString(vramFile).trim()) / (1024 * 1024); }
                            catch (NumberFormatException ignored) { }
                        }
                        cards.add(n + " vendor=" + vendor + " device=" + device);
                    }
                }
            }
        } catch (IOException e) {
            Log.warn("hardware", "drm probe failed: " + e.getMessage());
        }
        String lspci = runQuietly(new String[]{"lspci"}, "VGA compatible controller");
        StringBuilder sb = new StringBuilder();
        if (!lspci.isEmpty()) sb.append(lspci);
        else if (!cards.isEmpty()) sb.append(String.join("; ", cards));
        else sb.append("not detected");
        return new String[]{sb.toString(), vram == null ? "none" : vram.toString()};
    }

    private static String runQuietly(String[] cmd, String filter) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor();
            for (String line : out.split("\n")) {
                if (line.contains(filter)) return line.replaceFirst("^\\S+\\s+", "").trim();
            }
        } catch (Exception ignored) { }
        return "";
    }
}
