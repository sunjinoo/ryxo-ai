package com.ryxo.ai.link;

import com.ryxo.ai.core.AppPaths;
import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * The membership entry that lets RYXO Desktop open a session with this app.
 *
 * <p>Desktop does not look inside this app's settings folder. It reads the shared directory
 * {@code ${XDG_DATA_HOME:-~/.local/share}/ryxo-ecosystem/link} and opens every {@code .link} file there that is not
 * its own, deriving the key from the app name written inside the file. So this app writes one entry of its own there,
 * under the same 32-byte code Desktop's build carries. Without that entry Desktop's gate stays shut and its Assistant
 * answers with the built-in engine instead of this one, which looks like a link that does not work.
 *
 * <p>The code is provisioned, never minted: a property for a test, a file in this app's data folder for a machine that
 * carries it that way, or the resource baked into a package at build time from a file outside this repository. It is
 * never printed, never logged and never written anywhere but inside the encrypted entry.
 */
public final class EcosystemLink {

    public static final String FILE_NAME = "ecosystem.link";
    public static final String INFO = "ryxo-link-v1:";
    public static final int VERSION = 1;
    /** The name this app writes in its own entry, and the name Desktop derives the key from. */
    public static final String APP = "RYXO AI";
    /** What the token is derived over. Fixed on both sides, so one string means one token. */
    public static final String PAIR_TOKEN_INPUT = "ryxo-pair-v1";

    private EcosystemLink() { }

    /**
     * The 32 bytes this build carries, or null when it carries none.
     *
     * A Lite build carries none by design, and this app then writes no entry at all: an entry it could not open would
     * be worse than no entry, because Desktop would read a member that cannot answer.
     */
    public static byte[] code() {
        String prop = System.getProperty("ryxo.ecosystemCode", "");
        if (prop != null && !prop.isBlank()) {
            try {
                return Base64.getDecoder().decode(prop.trim());
            } catch (RuntimeException e) {
                return null;
            }
        }
        Path provisioned = AppPaths.root().resolve("ecosystem-code.txt");
        try {
            if (Files.isRegularFile(provisioned)) {
                return Base64.getDecoder().decode(Files.readString(provisioned, StandardCharsets.UTF_8).trim());
            }
        } catch (Exception ignored) {
            // fall through to the packaged copy
        }
        try (InputStream in = EcosystemLink.class.getResourceAsStream("/ecosystem-code.txt")) {
            if (in != null) {
                return Base64.getDecoder().decode(new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
            }
        } catch (Exception ignored) {
            // no code
        }
        return null;
    }

    /**
     * The token both halves derive from the code they already carry.
     *
     * HMAC-SHA256 over a fixed string with the 32-byte code as the key: nothing new to provision, nothing to exchange,
     * and a program that does not hold the code cannot produce it. It is what makes a session mean something on a
     * machine where any local process can reach the port.
     */
    public static String pairToken() {
        byte[] code = code();
        if (code == null) return "";
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(code, "HmacSHA256"));
            byte[] out = mac.doFinal(PAIR_TOKEN_INPUT.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            Log.warn("link", "cannot derive the pair token: " + e.getClass().getSimpleName());
            return "";
        }
    }

    /** Whether a token that arrived on the wire is the one this build's code produces. */
    public static boolean tokenMatches(String sent) {
        String mine = pairToken();
        if (mine.isEmpty() || sent == null) return false;
        return java.security.MessageDigest.isEqual(
                mine.getBytes(StandardCharsets.UTF_8), sent.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    public static Path sharedDir() {
        String override = System.getProperty("ryxo.sharedDir", "");
        if (override != null && !override.isBlank()) return Paths.get(override);
        String base = System.getenv("XDG_DATA_HOME");
        Path root = (base == null || base.isBlank())
                ? Paths.get(System.getProperty("user.home", "."), ".local", "share")
                : Paths.get(base);
        return root.resolve("ryxo-ecosystem");
    }

    public static Path ownEntry() {
        return sharedDir().resolve("link").resolve(APP + ".link");
    }

    public static Path pairFile() {
        return sharedDir().resolve("pair.json");
    }

    /** What the shared directory says about the pair, after this app wrote its own entry. */
    public static final class Pair {
        public final boolean linked;
        public final String peer;
        public final String problem;
        Pair(boolean linked, String peer, String problem) {
            this.linked = linked;
            this.peer = peer == null ? "" : peer;
            this.problem = problem == null ? "" : problem;
        }
    }

    /** A peer entry as this build reads it. */
    public static final class Peer {
        public final String app;
        public final String edition;
        public final boolean linked;
        public final String problem;
        Peer(String app, String edition, boolean linked, String problem) {
            this.app = app == null ? "" : app;
            this.edition = edition == null ? "" : edition;
            this.linked = linked;
            this.problem = problem == null ? "" : problem;
        }
    }

    /**
     * Writes this app's entry and reports the pair. Desktop's side does the same, and the pair record is written by
     * whichever of the two finds the other first; a record that no longer opens is pruned rather than trusted.
     */
    public static Pair sync(String edition, String version) {
        byte[] code = code();
        if (code == null) return new Pair(false, "", "this build carries no code");
        Path mine = ownEntry();
        if (!writeEntry(mine, code, APP, edition)) return new Pair(false, "", "the entry could not be written");
        try {
            List<Peer> peers = new ArrayList<Peer>();
            Path dir = mine.getParent();
            if (dir != null && Files.isDirectory(dir)) {
                try (var s = Files.list(dir)) {
                    for (Path f : (Iterable<Path>) s::iterator) {
                        if (!f.getFileName().toString().endsWith(".link")) continue;
                        if (f.equals(mine)) continue;
                        Peer p = readEntry(f, code);
                        if (p.linked) peers.add(p);
                    }
                }
            }
            if (peers.isEmpty()) {
                Files.deleteIfExists(pairFile());
                return new Pair(false, "", "no peer");
            }
            if (readPair(code) != null) return new Pair(true, peers.get(0).app + " " + peers.get(0).edition, "");
            String payload = "{\"id\":\"" + newId() + "\",\"apps\":["
                    + "{\"app\":" + Json.write(APP) + ",\"edition\":" + Json.write(edition) + ",\"version\":" + Json.write(version) + "},"
                    + "{\"app\":" + Json.write(peers.get(0).app) + ",\"edition\":" + Json.write(peers.get(0).edition) + ",\"version\":\"\"},"
                    + "\"linked_at\":\"" + java.time.OffsetDateTime.now() + "\"}";
            writePayload(pairFile(), code, "pair", "pair", payload);
            Log.info("link", "paired with " + peers.get(0).app + " " + peers.get(0).edition);
            return new Pair(true, peers.get(0).app + " " + peers.get(0).edition, "");
        } catch (Exception e) {
            return new Pair(false, "", "sync failed: " + e.getClass().getSimpleName());
        }
    }

    /** Writes one entry at the given path with the given code. Returns false when it could not be written. */
    public static boolean writeEntry(Path file, byte[] code, String app, String edition) {
        if (code == null || file == null) return false;
        try {
            byte[] salt = new byte[16];
            byte[] nonce = new byte[12];
            new SecureRandom().nextBytes(salt);
            new SecureRandom().nextBytes(nonce);
            String payload = "{\"code\":\"" + Base64.getEncoder().encodeToString(code)
                    + "\",\"written_at\":\"" + java.time.OffsetDateTime.now() + "\"}";
            byte[] ct = seal(code, salt, nonce, INFO + app, VERSION + "|" + app + "|" + edition, payload);
            String line = "{\"v\":" + VERSION + ",\"app\":" + Json.write(app) + ",\"edition\":" + Json.write(edition)
                    + ",\"alg\":\"AES-256-GCM\",\"kdf\":\"HKDF-SHA256\",\"salt\":\""
                    + Base64.getEncoder().encodeToString(salt) + "\",\"nonce\":\""
                    + Base64.getEncoder().encodeToString(nonce) + "\",\"ct\":\""
                    + Base64.getEncoder().encodeToString(ct) + "\"}";
            Path parent = file.getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(file, line + "\n", StandardCharsets.UTF_8);
            return true;
        } catch (Exception e) {
            Log.warn("link", "cannot write the membership entry: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /** Reads one entry with the given code. Never throws: anything unreadable is simply not a peer. */
    public static Peer readEntry(Path file, byte[] code) {
        if (code == null) return new Peer("", "", false, "this build carries no code");
        if (file == null || !Files.isRegularFile(file)) return new Peer("", "", false, "no file");
        try {
            Map<String, Object> m = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8).trim());
            int v = (int) Json.dbl(m.get("v"), 0);
            String app = Json.str(m.get("app"), "");
            String edition = Json.str(m.get("edition"), "");
            if (v != VERSION) return new Peer(app, edition, false, "unknown version " + v);
            if (app.isBlank()) return new Peer(app, edition, false, "no app name");
            String body = open(code, m, INFO + app, v + "|" + app + "|" + edition);
            if (body == null) return new Peer(app, edition, false, "the codes do not match");
            if (!body.contains("\"code\"")) return new Peer(app, edition, false, "no code inside");
            return new Peer(app, edition, true, "");
        } catch (Exception e) {
            return new Peer("", "", false, "unreadable: " + e.getClass().getSimpleName());
        }
    }

    private static void writePayload(Path file, byte[] code, String app, String edition, String payload) throws Exception {
        byte[] salt = new byte[16];
        byte[] nonce = new byte[12];
        new SecureRandom().nextBytes(salt);
        new SecureRandom().nextBytes(nonce);
        byte[] ct = seal(code, salt, nonce, INFO + app, VERSION + "|" + app + "|" + edition, payload);
        Path parent = file.getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.writeString(file, "{\"v\":" + VERSION + ",\"app\":" + Json.write(app) + ",\"edition\":" + Json.write(edition)
                + ",\"alg\":\"AES-256-GCM\",\"kdf\":\"HKDF-SHA256\",\"salt\":\""
                + Base64.getEncoder().encodeToString(salt) + "\",\"nonce\":\""
                + Base64.getEncoder().encodeToString(nonce) + "\",\"ct\":\""
                + Base64.getEncoder().encodeToString(ct) + "\"}\n", StandardCharsets.UTF_8);
    }

    /** The pair id, or null when there is no pair record that opens with this code. */
    static String readPair(byte[] code) {
        Path f = pairFile();
        if (!Files.isRegularFile(f)) return null;
        try {
            Map<String, Object> m = Json.parseObject(Files.readString(f, StandardCharsets.UTF_8).trim());
            int v = (int) Json.dbl(m.get("v"), 0);
            String body = open(code, m, INFO + Json.str(m.get("app"), ""),
                    v + "|" + Json.str(m.get("app"), "") + "|" + Json.str(m.get("edition"), ""));
            if (body == null) return null;
            String id = Json.str(Json.parseObject(body).get("id"), "");
            return id.isBlank() ? null : id;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] seal(byte[] code, byte[] salt, byte[] nonce, String info, String aad, String payload)
            throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(hkdf(code, salt, info), "AES"), new GCMParameterSpec(128, nonce));
        c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
        return c.doFinal(payload.getBytes(StandardCharsets.UTF_8));
    }

    /** Opens an envelope, or null when it does not open with this code. */
    private static String open(byte[] code, Map<String, Object> m, String info, String aad) {
        try {
            byte[] salt = Base64.getDecoder().decode(Json.str(m.get("salt"), ""));
            byte[] nonce = Base64.getDecoder().decode(Json.str(m.get("nonce"), ""));
            byte[] ct = Base64.getDecoder().decode(Json.str(m.get("ct"), ""));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(hkdf(code, salt, info), "AES"), new GCMParameterSpec(128, nonce));
            c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** HKDF-SHA256, one 32-byte block: the same derivation the desktop half uses, so one code opens both entries. */
    static byte[] hkdf(byte[] ikm, byte[] salt, String info) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(salt == null || salt.length == 0 ? new byte[32] : salt, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        mac.update(info.getBytes(StandardCharsets.UTF_8));
        mac.update((byte) 1);
        byte[] out = mac.doFinal();
        byte[] key = new byte[32];
        System.arraycopy(out, 0, key, 0, 32);
        return key;
    }

    private static String newId() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder(32);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
