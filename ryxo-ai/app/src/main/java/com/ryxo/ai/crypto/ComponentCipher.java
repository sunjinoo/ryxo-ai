package com.ryxo.ai.crypto;

import com.ryxo.ai.core.Util;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Encrypts and decrypts one installed component file.
 *
 * The file is AES-256-GCM in 64 KiB records, so a 5 GB model never has to sit in memory: it streams through in both
 * directions. Every record carries its own nonce and its own tag, and the record index is authenticated as
 * additional data, so records cannot be reordered. The header carries the component id, the plaintext size and the
 * plaintext SHA-256, and the whole plaintext is checked against that hash after decryption, so a truncated or
 * altered file fails loudly instead of producing a model that quietly misbehaves.
 */
public final class ComponentCipher {

    public static final byte[] MAGIC = "RYXOENC1".getBytes(StandardCharsets.US_ASCII);
    public static final int VERSION = 1;
    public static final int RECORD = 64 * 1024;
    private static final int TAG_BITS = 128;

    private ComponentCipher() {}

    /** What the encrypted file says about itself, readable without the key. */
    public static final class Header {
        public final int version;
        public final String componentId;
        public final long plainSize;
        public final String plainSha256;
        public final String keyId;

        Header(int version, String componentId, long plainSize, String plainSha256, String keyId) {
            this.version = version;
            this.componentId = componentId;
            this.plainSize = plainSize;
            this.plainSha256 = plainSha256;
            this.keyId = keyId;
        }
    }

    public static Header readHeader(Path encrypted) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(encrypted)))) {
            return readHeader(in, null);
        }
    }

    private static Header readHeader(DataInputStream in, byte[] prefixOut) throws IOException {
        byte[] magic = new byte[MAGIC.length];
        in.readFully(magic);
        if (!Arrays.equals(magic, MAGIC)) throw new IOException("not an encrypted RYXO AI component file");
        int version = in.readInt();
        if (version != VERSION) throw new IOException("component file format " + version + " is not supported");
        byte[] keyId = new byte[8];
        in.readFully(keyId);
        String componentId = in.readUTF();
        byte[] prefix = new byte[4];
        in.readFully(prefix);
        if (prefixOut != null) System.arraycopy(prefix, 0, prefixOut, 0, 4);
        long plainSize = in.readLong();
        byte[] sha = new byte[32];
        in.readFully(sha);
        return new Header(version, componentId, plainSize, Util.hex(sha), Util.hex(keyId));
    }

    /** Encrypt {@code in} into {@code out}. The output appears whole or not at all. */
    public static Header encrypt(Path in, Path out, String componentId, InstallKey key) throws IOException {
        long size = Files.size(in);
        byte[] sha = sha256(in);
        byte[] prefix = new byte[4];
        new SecureRandom().nextBytes(prefix);
        Path parent = out.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        Path tmp = parent.resolve(out.getFileName().toString() + ".part");
        Files.deleteIfExists(tmp);
        try (OutputStream os = new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16);
             DataOutputStream d = new DataOutputStream(os);
             InputStream is = new BufferedInputStream(Files.newInputStream(in), 1 << 16)) {
            d.write(MAGIC);
            d.writeInt(VERSION);
            d.write(key.keyId());
            d.writeUTF(componentId);
            d.write(prefix);
            d.writeLong(size);
            d.write(sha);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            byte[] buf = new byte[RECORD];
            long index = 0;
            while (true) {
                int n = fill(is, buf);
                if (n <= 0) break;
                c.init(Cipher.ENCRYPT_MODE, key.key(), new GCMParameterSpec(TAG_BITS, nonce(prefix, index)));
                c.updateAAD(aad(componentId, index));
                byte[] ct = c.doFinal(buf, 0, n);
                d.writeInt(ct.length);
                d.write(ct);
                index++;
            }
            d.flush();
        } catch (IOException e) {
            Files.deleteIfExists(tmp);
            throw e;
        } catch (Exception e) {
            Files.deleteIfExists(tmp);
            throw new IOException("cannot encrypt " + in + ": " + e.getMessage(), e);
        }
        Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        return new Header(VERSION, componentId, size, Util.hex(sha), key.keyIdHex());
    }

    /** Decrypt {@code in} into {@code out}. A wrong key, a foreign component or any tampering leaves no file behind. */
    public static Header decrypt(Path in, Path out, String componentId, InstallKey key) throws IOException {
        Path parent = out.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        Path tmp = parent.resolve(out.getFileName().toString() + ".part");
        Files.deleteIfExists(tmp);
        try (OutputStream os = new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16)) {
            Header header = process(in, componentId, key, os);
            os.flush();
            Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
            return header;
        } catch (IOException e) {
            Files.deleteIfExists(tmp);
            throw e;
        }
    }

    /**
     * Decrypt the whole file and throw the result away, checking every record, the recorded size and the recorded
     * SHA-256. This is how a damaged installed component is found: reading the header alone cannot see a flipped byte
     * in the body. Costs one pass over the file and no extra disk space.
     */
    public static boolean verify(Path in, String componentId, InstallKey key) {
        try {
            process(in, componentId, key, null);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static Header process(Path in, String componentId, InstallKey key, OutputStream sink) throws IOException {
        try (InputStream raw = new BufferedInputStream(Files.newInputStream(in), 1 << 16);
             DataInputStream d = new DataInputStream(raw)) {
            byte[] prefix = new byte[4];
            Header header = readHeader(d, prefix);
            if (!header.componentId.equals(componentId)) {
                throw new IOException("this file holds '" + header.componentId + "', not '" + componentId + "'");
            }
            if (!header.keyId.equals(key.keyIdHex())) {
                throw new IOException("this component was encrypted for another installation");
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            MessageDigest md = Util.sha256Digest();
            long index = 0;
            long written = 0;
            while (true) {
                int len;
                try {
                    len = d.readInt();
                } catch (java.io.EOFException end) {
                    break;
                }
                if (len <= 0 || len > RECORD + 64) throw new IOException("component file is damaged at record " + index);
                byte[] ct = new byte[len];
                d.readFully(ct);
                c.init(Cipher.DECRYPT_MODE, key.key(), new GCMParameterSpec(TAG_BITS, nonce(prefix, index)));
                c.updateAAD(aad(componentId, index));
                byte[] pt;
                try {
                    pt = c.doFinal(ct);
                } catch (Exception e) {
                    throw new IOException("component file failed its integrity check (wrong key, or it was altered)");
                }
                if (sink != null) sink.write(pt);
                md.update(pt);
                written += pt.length;
                index++;
            }
            if (written != header.plainSize) {
                throw new IOException("component file is short: expected " + header.plainSize + " bytes, got " + written);
            }
            if (!Util.hex(md.digest()).equals(header.plainSha256)) {
                throw new IOException("component content does not match its recorded SHA-256");
            }
            return header;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("cannot decrypt " + in + ": " + e.getMessage(), e);
        }
    }

    public static byte[] encryptBytes(byte[] plain, String componentId, InstallKey key) throws IOException {
        Path dir = Files.createTempDirectory("ryxo-enc-");
        try {
            Path a = dir.resolve("plain.bin");
            Path b = dir.resolve("cipher.bin");
            Files.write(a, plain);
            encrypt(a, b, componentId, key);
            return Files.readAllBytes(b);
        } finally {
            Util.deleteTree(dir);
        }
    }

    public static byte[] decryptBytes(byte[] cipher, String componentId, InstallKey key) throws IOException {
        Path dir = Files.createTempDirectory("ryxo-dec-");
        try {
            Path a = dir.resolve("cipher.bin");
            Path b = dir.resolve("plain.bin");
            Files.write(a, cipher);
            decrypt(a, b, componentId, key);
            return Files.readAllBytes(b);
        } finally {
            Util.deleteTree(dir);
        }
    }

    private static byte[] nonce(byte[] prefix, long index) {
        byte[] n = new byte[12];
        System.arraycopy(prefix, 0, n, 0, 4);
        for (int i = 0; i < 8; i++) n[4 + i] = (byte) ((index >>> (56 - 8 * i)) & 0xFF);
        return n;
    }

    private static byte[] aad(String componentId, long index) {
        byte[] id = componentId.getBytes(StandardCharsets.UTF_8);
        byte[] aad = new byte[MAGIC.length + id.length + 8];
        System.arraycopy(MAGIC, 0, aad, 0, MAGIC.length);
        System.arraycopy(id, 0, aad, MAGIC.length, id.length);
        for (int i = 0; i < 8; i++) aad[MAGIC.length + id.length + i] = (byte) ((index >>> (56 - 8 * i)) & 0xFF);
        return aad;
    }

    private static int fill(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    public static byte[] sha256(Path p) throws IOException {
        MessageDigest md = Util.sha256Digest();
        try (InputStream in = new BufferedInputStream(Files.newInputStream(p), 1 << 16)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        return md.digest();
    }
}
