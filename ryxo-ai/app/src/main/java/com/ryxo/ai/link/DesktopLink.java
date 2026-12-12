package com.ryxo.ai.link;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Log;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The link between RYXO AI and RYXO Desktop, as files in known folders.
 *
 * Each app writes one small file, {@code ryxo-link.json}, at the root of its own data folder. The file says what the
 * app is, which folder holds its data, and the two folders it shares: {@code outbox}, where it leaves files for the
 * other app, and {@code inbox}, where the other app leaves files for it. A file leaves one app from its outbox and
 * arrives in the other app's inbox, so no app ever reads what it just wrote. Nothing else is involved: no socket, no
 * service, no registry entry, no environment variable. A person can read the file, move the folders, and undo the
 * link by deleting it.
 *
 * The descriptor is the primary source: {@link #discover} finds the other app by looking where it says it lives, so a
 * person never has to choose a folder before the link works. A chosen folder is only an override for a machine where
 * the other app was installed somewhere unusual.
 *
 * The link never guesses. A folder with no descriptor means the other app is not installed; a descriptor that cannot
 * be parsed is reported as found but unreadable; a descriptor that asks for a newer schema is reported as newer than
 * this build. Those are three different sentences on screen, and nothing is written into a folder in any of them.
 */
public final class DesktopLink {

    /** The name both apps agree on. One shape, written by both halves. */
    public static final String FILE = "ryxo-link.json";

    /** The version of that shape this build understands. */
    public static final int SCHEMA = 1;

    public static final String PRODUCT_AI = "RYXO AI";
    public static final String PRODUCT_DESKTOP = "RYXO Desktop";

    private DesktopLink() {}

    /** What the other app said about itself, once its descriptor has been read and its folders exist. */
    public static final class Peer {
        public final String product;
        public final String edition;
        public final String version;
        public final String sourceCommit;
        public final int schema;
        public final Path dataDir;
        public final Path outbox;
        public final Path inbox;
        public final Path descriptor;

        Peer(String product, String edition, String version, String sourceCommit, int schema,
             Path dataDir, Path outbox, Path inbox, Path descriptor) {
            this.product = product;
            this.edition = edition;
            this.version = version;
            this.sourceCommit = sourceCommit;
            this.schema = schema;
            this.dataDir = dataDir;
            this.outbox = outbox;
            this.inbox = inbox;
            this.descriptor = descriptor;
        }
    }

    /** One honest answer per situation, so the page never has to invent a state. */
    public enum State {
        /** The other app is not installed: no descriptor anywhere we looked, and no override chosen. */
        NOT_INSTALLED,
        /** A descriptor exists but cannot be parsed. */
        UNREADABLE,
        /** The descriptor is newer than this build understands. */
        TOO_NEW,
        /** The descriptor parsed, but a folder it names is gone. */
        FOLDER_GONE,
        /** Linked: the descriptor parsed and both shared folders exist. */
        LINKED
    }

    public static final class Result {
        public final State state;
        public final Peer peer;
        /** The path or detail the sentence needs, empty when there is nothing useful to add. */
        public final String detail;

        Result(State state, Peer peer, String detail) {
            this.state = state;
            this.peer = peer;
            this.detail = detail;
        }

        public boolean linked() { return state == State.LINKED; }
    }

    /**
     * The folder names two independent codebases give the same product. They are the thing the two halves get wrong,
     * so the search is generous: a false "not installed" on a machine where both apps are running is the worst answer
     * this class can give, and a few extra exists() calls cost nothing.
     */
    public static final String[] NAMES = {"Ryxo", "RYXO AI", "Ryxo-AI", "RYXO-AI"};

    /** Where the other app says it keeps its data, on this machine. */
    public static List<Path> candidates(Path aiDataRoot) {
        return candidates(aiDataRoot, System.getProperty("os.name", "").toLowerCase(),
                System.getenv("APPDATA"), System.getenv("LOCALAPPDATA"), System.getProperty("user.home", ""));
    }

    /**
     * The same list, with the machine's facts passed in, so a test can check every name on every platform without
     * being on that platform. Order: the other app's folder beside our own data root, then both application-data
     * folders under every name the product is known by, then the system's usual place for application data.
     */
    public static List<Path> candidates(Path aiDataRoot, String os, String appData, String localAppData, String home) {
        List<Path> out = new ArrayList<Path>();
        if (aiDataRoot != null && aiDataRoot.getParent() != null) {
            for (String n : NAMES) out.add(aiDataRoot.getParent().resolve(n));
        }
        if (os.contains("win")) {
            for (String n : NAMES) {
                if (appData != null && !appData.trim().isEmpty()) out.add(Path.of(appData, n));
                if (localAppData != null && !localAppData.trim().isEmpty()) out.add(Path.of(localAppData, n));
            }
        } else if (os.contains("mac")) {
            for (String n : NAMES) out.add(Path.of(home, "Library", "Application Support", n));
        } else {
            for (String n : NAMES) {
                out.add(Path.of(home, ".local", "share", n.toLowerCase()));
                out.add(Path.of(home, ".config", n.toLowerCase()));
            }
        }
        return out;
    }

    /** The folder this build is running from, which is one of the places the other app may sit beside. */
    public static Path appFolder() {
        try {
            java.security.CodeSource cs = DesktopLink.class.getProtectionDomain().getCodeSource();
            if (cs == null || cs.getLocation() == null) return null;
            Path p = Path.of(cs.getLocation().toURI());
            return Files.isDirectory(p) ? p : p.getParent();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * What the link button does: look for the other app's file itself, without being told where to look. The order is
     * every place {@link #candidates} names, then the folder this build runs from and its neighbours. Nothing found is
     * reported as not installed, and only then is the folder picker the last resort.
     */
    public static Result search(Path aiDataRoot, Path appFolder) {
        List<Path> dirs = new ArrayList<Path>(candidates(aiDataRoot));
        if (appFolder != null) {
            dirs.add(appFolder);
            if (appFolder.getParent() != null) {
                for (String n : NAMES) dirs.add(appFolder.getParent().resolve(n));
            }
        }
        String cwd = System.getProperty("user.dir", "");
        if (!cwd.isEmpty()) dirs.add(Path.of(cwd));
        for (Path d : dirs) {
            if (d == null || !Files.isDirectory(d)) continue;
            Result r = read(d, aiDataRoot);
            if (r.state != State.NOT_INSTALLED) {
                Log.info("link", "found the other app at " + d);
                return r;
            }
        }
        return new Result(State.NOT_INSTALLED, null, "");
    }

    /**
     * Finds the other app without being told: the chosen folder if there is one, then every place it says it lives.
     * Returns the first answer that is not "no descriptor here", so a broken descriptor is reported rather than
     * skipped for the next candidate.
     */
    public static Result discover(Path aiDataRoot, String chosenFolder) {
        if (chosenFolder != null && !chosenFolder.trim().isEmpty()) {
            return read(Path.of(chosenFolder));
        }
        List<Path> tried = new ArrayList<Path>();
        for (Path folder : candidates(aiDataRoot)) {
            if (!Files.isDirectory(folder)) continue;
            tried.add(folder);
            Result r = read(folder, aiDataRoot);
            if (r.state != State.NOT_INSTALLED) return r;
        }
        return new Result(State.NOT_INSTALLED, null, tried.isEmpty() ? "" : tried.get(0).toString());
    }

    /** Reads the descriptor in one folder. */
    public static Result read(Path folder) {
        return read(folder, null);
    }

    /**
     * Reads the descriptor in one folder, refusing anything that is this app's own.
     *
     * A link to yourself is the worst answer this class can give: the page says "linked" and nothing is linked. Two
     * independent tests catch it, because one of them alone can be defeated by a mistake: the file must not name our
     * own product, and the data folder it names must not be this app's own data folder, compared as canonical paths
     * rather than as strings.
     */
    public static Result read(Path folder, Path ownDataRoot) {
        if (folder == null || folder.toString().trim().isEmpty()) {
            return new Result(State.NOT_INSTALLED, null, "");
        }
        Path descriptor = folder.resolve(FILE);
        if (!Files.isRegularFile(descriptor)) {
            return new Result(State.NOT_INSTALLED, null, descriptor.toString());
        }
        Map<String, Object> root;
        try {
            root = Json.parseObject(Util.readText(descriptor));
        } catch (Exception e) {
            return new Result(State.UNREADABLE, null, descriptor + " (" + e.getMessage() + ")");
        }
        int schema = Json.i(root.get("linkSchema"), 0);
        if (schema > SCHEMA) {
            return new Result(State.TOO_NEW, null, descriptor + " (schema " + schema + ", this build reads " + SCHEMA + ")");
        }
        Map<String, Object> shared = Json.obj(root.get("shared"));
        String product = Json.str(root.get("product"), "");
        String dataDir = Json.str(root.get("dataDir"), "");
        String outbox = Json.str(shared.get("outbox"), "");
        String inbox = Json.str(shared.get("inbox"), "");
        if (outbox.isEmpty() || inbox.isEmpty()) {
            return new Result(State.UNREADABLE, null, descriptor + " (no shared folders named)");
        }
        if (PRODUCT_AI.equalsIgnoreCase(product.trim())) {
            return new Result(State.NOT_INSTALLED, null, descriptor.toString());
        }
        if (!dataDir.isEmpty() && samePath(Path.of(dataDir), ownDataRoot)) {
            return new Result(State.NOT_INSTALLED, null, descriptor.toString());
        }
        Path out;
        Path in;
        try {
            out = Path.of(outbox);
            in = Path.of(inbox);
        } catch (Exception e) {
            return new Result(State.UNREADABLE, null, descriptor + " (bad path: " + e.getMessage() + ")");
        }
        if (!Files.isDirectory(out) || !Files.isDirectory(in)) {
            Path missing = Files.isDirectory(out) ? in : out;
            return new Result(State.FOLDER_GONE, null, missing.toString());
        }
        Peer peer = new Peer(product, Json.str(root.get("edition"), ""), Json.str(root.get("version"), ""),
                Json.str(root.get("sourceCommit"), ""), schema,
                dataDir.isEmpty() ? null : Path.of(dataDir), out, in, descriptor);
        return new Result(State.LINKED, peer, product + (peer.edition.isEmpty() ? "" : " " + peer.edition)
                + (peer.version.isEmpty() ? "" : " " + peer.version));
    }

    /** What the other app left for us, newest first, files only. */
    public static List<Path> outboxFiles(Peer peer) {
        List<Path> files = new ArrayList<Path>();
        if (peer == null || !Files.isDirectory(peer.outbox)) return files;
        try (var stream = Files.list(peer.outbox)) {
            stream.filter(Files::isRegularFile).forEach(files::add);
        } catch (IOException e) {
            Log.warn("link", "could not list " + peer.outbox + ": " + e.getMessage());
            return files;
        }
        files.sort(Comparator.comparingLong((Path p) -> {
            try {
                return Files.getLastModifiedTime(p).toMillis();
            } catch (IOException e) {
                return 0L;
            }
        }).reversed());
        return files;
    }

    /**
     * Leaves a file for the other app in its inbox. The name is kept unless something with that name is already
     * there, in which case the name gets a numeric suffix so nothing of theirs is overwritten.
     */
    public static Path send(Peer peer, Path source) throws IOException {
        if (peer == null || !Files.isDirectory(peer.inbox)) throw new IOException("the other app's inbox is not there");
        if (!Files.isRegularFile(source)) throw new IOException("not a file: " + source);
        Path target = peer.inbox.resolve(source.getFileName().toString());
        int n = 1;
        while (Files.exists(target)) {
            String name = source.getFileName().toString();
            int dot = name.lastIndexOf('.');
            String stem = dot > 0 ? name.substring(0, dot) : name;
            String ext = dot > 0 ? name.substring(dot) : "";
            target = peer.inbox.resolve(stem + "-" + n + ext);
            n++;
        }
        Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
        Log.info("link", "left " + target.getFileName() + " in " + peer.product + "'s inbox");
        return target;
    }

    /** Writes text to a file so a reader never sees half of it: a temporary file beside it, then one move. */
    public static void writeAtomically(Path target, String text) throws IOException {
        Path dir = target.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, ".ryxo-link-", ".tmp");
        try {
            Files.writeString(tmp, text);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Two paths as the filesystem sees them, not as two strings: a link that compared text would call the same folder
     * different because one side used a short name, a trailing slash or different case on Windows.
     */
    static boolean samePath(Path a, Path b) {
        if (a == null || b == null) return false;
        try {
            Path ra = a.toRealPath();
            Path rb = b.toRealPath();
            return ra.equals(rb);
        } catch (Exception e) {
            return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
        }
    }

    /** This app's own descriptor, so the other half can read us the same way. */
    public static Path writeOwn(Path dataRoot, String version, String sourceCommit) throws IOException {
        return writeOwn(dataRoot, version, sourceCommit, "");
    }

    /**
     * The descriptor this app writes about itself, with the edition filled in.
     *
     * Every writer goes through here. Before, the boot wrote the edition and the settings panel wrote an empty one
     * over it, so the file the other app reads said the edition was unknown.
     */
    public static Path writeOwnForEdition(Path dataRoot, String version, String editionId) throws IOException {
        return writeOwn(dataRoot, version, "", editionId == null ? "" : editionId);
    }

    /** The same, naming the edition this build is, so the other app can say which one it found. */
    public static Path writeOwn(Path dataRoot, String version, String sourceCommit, String edition) throws IOException {
        Path shared = dataRoot.resolve("shared");
        Path outbox = shared.resolve("outbox");
        Path inbox = shared.resolve("inbox");
        Files.createDirectories(outbox);
        Files.createDirectories(inbox);
        Map<String, Object> sharedMap = new LinkedHashMap<String, Object>();
        sharedMap.put("outbox", outbox.toAbsolutePath().toString());
        sharedMap.put("inbox", inbox.toAbsolutePath().toString());
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("linkSchema", SCHEMA);
        root.put("product", PRODUCT_AI);
        root.put("edition", edition == null ? "" : edition);
        root.put("version", version == null ? "" : version);
        root.put("sourceCommit", sourceCommit == null ? "" : sourceCommit);
        root.put("dataDir", dataRoot.toAbsolutePath().toString());
        root.put("shared", sharedMap);
        root.put("writtenAt", Util.nowIso());
        root.put("note", "Written by RYXO AI. The other RYXO app reads this file to find our shared folders. "
                + "Delete it to unlink; nothing else on this machine is affected.");
        Path file = dataRoot.resolve(FILE);
        writeAtomically(file, Json.pretty(root));
        return file;
    }
}
