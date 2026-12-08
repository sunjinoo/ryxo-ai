package com.ryxo.ai.crypto;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The key that protects installed component files at rest.
 *
 * It belongs to one installation: a random secret created on this machine, mixed with a machine identifier and
 * stretched with PBKDF2-HMAC-SHA256. That stops an installed component from being copied to another machine, or
 * dropped into another program, and opened there.
 *
 * What it cannot do is protect the files from the person who owns the machine and runs our code on it. The
 * application has to decrypt locally, with no server involved, so the key has to be reachable locally. Anyone who
 * reverse-engineers the application on their own machine can recover it. This is stated in the product too, not
 * only here. See docs/ENCRYPTION.md.
 */
public final class InstallKey {

    public static final int ITERATIONS = 210_000;
    private static final int VERSION = 1;
    private static InstallKey current;

    private final SecretKey key;
    private final byte[] keyId;
    private final String machine;
    private final Path file;

    private InstallKey(SecretKey key, Path file, String machine) throws IOException {
        this.key = key;
        this.file = file;
        this.machine = machine;
        MessageDigest d = Util.sha256Digest();
        byte[] digest = d.digest(("ryxo-component-key-id:" + Util.hex(key.getEncoded())).getBytes(StandardCharsets.UTF_8));
        this.keyId = new byte[8];
        System.arraycopy(digest, 0, this.keyId, 0, 8);
    }

    /** The installation key, created on first use and kept in the application data directory. */
    public static synchronized InstallKey loadOrCreate() throws IOException {
        if (current != null) return current;
        Path f = keyFile();
        String machine = machineId();
        byte[] salt;
        byte[] secret;
        if (Files.isRegularFile(f)) {
            Map<String, Object> m = Json.parseObject(Util.readText(f));
            int version = Json.i(m.get("version"), 0);
            if (version != VERSION) throw new IOException("keystore version " + version + " is not supported");
            salt = Base64.getDecoder().decode(Json.str(m.get("salt"), ""));
            secret = Base64.getDecoder().decode(Json.str(m.get("secret"), ""));
            if (salt.length < 16 || secret.length < 32) throw new IOException("keystore is damaged: " + f);
        } else {
            SecureRandom r = new SecureRandom();
            salt = new byte[16];
            secret = new byte[32];
            r.nextBytes(salt);
            r.nextBytes(secret);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("version", VERSION);
            m.put("salt", Base64.getEncoder().encodeToString(salt));
            m.put("secret", Base64.getEncoder().encodeToString(secret));
            m.put("machine", machine);
            m.put("created", Util.nowIso());
            m.put("note", "Key material for decrypting installed components. Deleting this file makes the installed "
                    + "components unreadable; reinstall them to get a working set again.");
            Files.createDirectories(f.toAbsolutePath().getParent());
            Util.writeText(f, Json.pretty(m));
            restrict(f);
        }
        SecretKey k = derive(secret, salt, machine);
        current = new InstallKey(k, f, machine);
        return current;
    }

    /** Derive a key from an explicit secret, used by the self-test to prove two installations do not open each other's files. */
    public static InstallKey forSecret(byte[] secret, byte[] salt, String machine, Path file) throws IOException {
        return new InstallKey(derive(secret, salt, machine), file, machine);
    }

    private static SecretKey derive(byte[] secret, byte[] salt, String machine) throws IOException {
        try {
            byte[] material = new byte[secret.length + machine.getBytes(StandardCharsets.UTF_8).length];
            System.arraycopy(secret, 0, material, 0, secret.length);
            byte[] mid = machine.getBytes(StandardCharsets.UTF_8);
            System.arraycopy(mid, 0, material, secret.length, mid.length);
            SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            PBEKeySpec spec = new PBEKeySpec(new String(material, StandardCharsets.ISO_8859_1).toCharArray(), salt,
                    ITERATIONS, 256);
            byte[] raw = f.generateSecret(spec).getEncoded();
            spec.clearPassword();
            return new SecretKeySpec(raw, "AES");
        } catch (Exception e) {
            throw new IOException("cannot derive the installation key: " + e.getMessage(), e);
        }
    }

    public SecretKey key() { return key; }

    public byte[] keyId() { return keyId.clone(); }

    public String keyIdHex() { return Util.hex(keyId); }

    public String machine() { return machine; }

    public Path file() { return file; }

    public static Path keyFile() {
        return AppPaths.root().resolve("keystore.json");
    }

    /** A stable identifier for this machine, or "unbound-machine" when the platform will not give one. */
    public static String machineId() {
        String os = System.getProperty("os.name", "").toLowerCase();
        try {
            if (os.contains("win")) {
                String out = run("reg", "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid");
                int i = out.indexOf("MachineGuid");
                if (i >= 0) {
                    String[] parts = out.substring(i).trim().split("\\s+");
                    if (parts.length >= 3) return parts[parts.length - 1].trim();
                }
            } else if (os.contains("mac")) {
                String out = run("ioreg", "-rd1", "-c", "IOPlatformExpertDevice");
                int i = out.indexOf("IOPlatformUUID");
                if (i >= 0) {
                    int q1 = out.indexOf('"', out.indexOf('=', i));
                    int q2 = out.indexOf('"', q1 + 1);
                    if (q1 > 0 && q2 > q1) return out.substring(q1 + 1, q2).trim();
                }
            } else {
                Path[] candidates = new Path[] {Path.of("/etc/machine-id"), Path.of("/var/lib/dbus/machine-id")};
                for (Path p : candidates) {
                    if (Files.isReadable(p)) {
                        String s = Util.readText(p).trim();
                        if (!s.isEmpty()) return s;
                    }
                }
            }
        } catch (Exception e) {
            Log.warn("InstallKey", "no machine identifier available: " + e.getMessage());
        }
        return "unbound-machine";
    }

    private static String run(String... cmd) throws IOException {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor();
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted reading the machine identifier");
        }
    }

    private static void restrict(Path f) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(f, perms);
        } catch (Exception ignored) {
            // Windows and file systems without POSIX permissions: the file is inside the per-user data directory.
        }
    }
}
