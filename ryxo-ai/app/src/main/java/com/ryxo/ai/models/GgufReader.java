package com.ryxo.ai.models;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the metadata block of a GGUF file. This is how the app knows a downloaded file is a real GGUF model and how it
 * gets the layer and head counts it needs to size the KV cache, instead of guessing those numbers.
 */
public final class GgufReader {

    public static final class Meta {
        public final int version;
        public final long tensorCount;
        public final Map<String, Object> values;
        public final Path file;

        Meta(Path file, int version, long tensorCount, Map<String, Object> values) {
            this.file = file;
            this.version = version;
            this.tensorCount = tensorCount;
            this.values = values;
        }

        public String str(String key) {
            Object v = values.get(key);
            return v == null ? null : String.valueOf(v);
        }

        public long num(String key, long def) {
            Object v = values.get(key);
            if (v instanceof Number) return ((Number) v).longValue();
            return def;
        }

        public String architecture() { return str("general.architecture"); }

        public String name() {
            String n = str("general.name");
            return n == null ? "" : n;
        }

        public String license() {
            String l = str("general.license");
            return l == null ? "" : l;
        }

        public int blockCount() { return (int) num(arch("block_count"), 0); }

        public int headCount() { return (int) num(arch("attention.head_count"), 0); }

        public int embeddingLength() { return (int) num(arch("embedding_length"), 0); }

        public int contextLength() { return (int) num(arch("context_length"), 0); }

        /** Head count for keys and values: a plain number in most files, a per-layer array in some. */
        public int headCountKv() {
            Object v = values.get(arch("attention.head_count_kv"));
            if (v instanceof Number) return ((Number) v).longValue() > 0 ? (int) ((Number) v).longValue() : headCount();
            if (v instanceof List) {
                List<?> l = (List<?>) v;
                int max = 0;
                for (Object o : l) if (o instanceof Number) max = Math.max(max, (int) ((Number) o).longValue());
                return max > 0 ? max : headCount();
            }
            return headCount();
        }

        private String arch(String suffix) {
            String a = architecture();
            return a == null || a.isEmpty() ? suffix : a + "." + suffix;
        }

        /** Bytes of KV cache per token, assuming f16 cache: layers * kvHeads * headDim * 2 (keys) * 2 (values). */
        public long kvBytesPerToken() {
            int layers = blockCount();
            int heads = headCount();
            int kvHeads = headCountKv();
            int emb = embeddingLength();
            if (layers <= 0 || heads <= 0 || emb <= 0) return 0;
            int headDim = emb / heads;
            return (long) layers * kvHeads * headDim * 2L * 2L;
        }
    }

    private GgufReader() {}

    public static Meta read(Path gguf) throws IOException {
        try (InputStream raw = Files.newInputStream(gguf);
             DataInputStream in = new DataInputStream(new BufferedInputStream(raw, 1 << 16))) {
            byte[] magic = new byte[4];
            in.readFully(magic);
            if (!(magic[0] == 'G' && magic[1] == 'G' && magic[2] == 'U' && magic[3] == 'F')) {
                throw new IOException("not a GGUF file: bad magic");
            }
            int version = Integer.reverseBytes(in.readInt());
            long tensorCount = Long.reverseBytes(in.readLong());
            long kvCount = Long.reverseBytes(in.readLong());
            Map<String, Object> values = new LinkedHashMap<String, Object>();
            for (long i = 0; i < kvCount; i++) {
                long keyLen = Long.reverseBytes(in.readLong());
                if (keyLen <= 0 || keyLen > 1 << 20) throw new IOException("bad metadata key length " + keyLen);
                byte[] kb = new byte[(int) keyLen];
                in.readFully(kb);
                String key = new String(kb, StandardCharsets.UTF_8);
                int type = Integer.reverseBytes(in.readInt());
                Object value = readValue(in, type, 0);
                values.put(key, value);
            }
            return new Meta(gguf, version, tensorCount, values);
        } catch (EOFException e) {
            throw new IOException("GGUF file ends inside the metadata block");
        }
    }

    private static Object readValue(DataInputStream in, int type, int depth) throws IOException {
        switch (type) {
            case 0: return (long) in.readUnsignedByte();
            case 1: return (long) in.readByte();
            case 2: return (long) Short.reverseBytes(in.readShort()) & 0xffffL;
            case 3: return (long) Short.reverseBytes(in.readShort());
            case 4: return Integer.toUnsignedLong(Integer.reverseBytes(in.readInt()));
            case 5: return (long) Integer.reverseBytes(in.readInt());
            case 6: return (double) Float.intBitsToFloat(Integer.reverseBytes(in.readInt()));
            case 7: return in.readUnsignedByte() != 0;
            case 8: {
                long len = Long.reverseBytes(in.readLong());
                if (len < 0 || len > (1 << 24)) throw new IOException("bad string length " + len);
                byte[] b = new byte[(int) len];
                in.readFully(b);
                return new String(b, StandardCharsets.UTF_8);
            }
            case 9: {
                if (depth > 2) throw new IOException("metadata arrays nested too deep");
                int elemType = Integer.reverseBytes(in.readInt());
                long count = Long.reverseBytes(in.readLong());
                if (count < 0 || count > (1 << 22)) throw new IOException("bad array length " + count);
                List<Object> list = new ArrayList<Object>((int) Math.min(count, 1024));
                for (long i = 0; i < count; i++) list.add(readValue(in, elemType, depth + 1));
                return list;
            }
            case 10: return Long.reverseBytes(in.readLong());
            case 11: return Long.reverseBytes(in.readLong());
            case 12: return Double.longBitsToDouble(Long.reverseBytes(in.readLong()));
            default: throw new IOException("unknown GGUF metadata type " + type);
        }
    }
}
