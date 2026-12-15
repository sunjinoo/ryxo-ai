package com.ryxo.ai.ext;

import com.ryxo.ai.core.Json;
import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * N-009: the developer side of extensions. Inspect a folder before it is installed, install it, list what is wrong
 * with it in words, put every extension into safe mode, and read the guide that describes the manifest.
 *
 * <p>Nothing here loads code: it decides whether a folder is a well formed extension and moves it into the
 * extensions directory. Enabling stays a separate, explicit step in {@link ExtensionManager}.
 */
public final class ExtensionDeveloper {

    /** The outcome of one install attempt. */
    public static final class Install {
        public final boolean ok;
        public final String id;
        public final List<String> problems;
        public final Path folder;

        Install(boolean ok, String id, List<String> problems, Path folder) {
            this.ok = ok;
            this.id = id;
            this.problems = problems;
            this.folder = folder;
        }

        public String summary() {
            if (ok) return "installed " + id;
            return "not installed: " + String.join("; ", problems);
        }
    }

    private ExtensionDeveloper() { }

    /** Everything wrong with a folder, in the words the panel shows. Empty means it would install. */
    public static List<String> problems(Path source) {
        List<String> out = new ArrayList<String>();
        if (source == null || !Files.isDirectory(source)) {
            out.add("that is not a folder");
            return out;
        }
        ExtensionManager.Info info = ExtensionManager.readManifest(source);
        if (info.error != null && !info.error.isEmpty()) {
            out.addAll(Arrays.asList(info.error.split("; ")));
        }
        return out;
    }

    /** Validates a folder and copies it into the extensions directory under its own id. */
    public static Install install(Path source, Path extensionsDir) throws IOException {
        List<String> problems = problems(source);
        if (!problems.isEmpty()) return new Install(false, source == null ? "" : String.valueOf(source.getFileName()),
                problems, null);
        ExtensionManager.Info info = ExtensionManager.readManifest(source);
        Path target = extensionsDir.resolve(info.id);
        if (Files.exists(target)) {
            return new Install(false, info.id, List.of("an extension with this id is already installed"), null);
        }
        Files.createDirectories(extensionsDir);
        copyTree(source, target);
        return new Install(true, info.id, List.of(), target);
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                Path rel = from.relativize(p);
                Path dest = to.resolve(rel.toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.copy(p, dest);
                }
            }
        }
    }

    /**
     * Safe mode: every extension is switched off in the state file, so a broken extension cannot keep the app from
     * starting. The folders stay where they are; enabling one again is a deliberate act.
     */
    public static int safeMode(Path extensionsDir) throws IOException {
        Files.createDirectories(extensionsDir);
        Path state = extensionsDir.resolve(".state.json");
        List<String> was = new ArrayList<String>();
        if (Files.isRegularFile(state)) {
            try {
                Map<String, Object> m = Json.parseObject(Util.readText(state));
                was.addAll(Json.strList(m.get("enabled")));
            } catch (RuntimeException ignored) {
                // An unreadable state file is exactly the case safe mode exists for: replace it.
            }
        }
        Util.writeText(state, Json.pretty(Json.map("enabled", new ArrayList<Object>())));
        return was.size();
    }

    /** The guide a developer reads before writing an extension. */
    public static String guide() {
        StringBuilder b = new StringBuilder();
        b.append("# Writing an extension for RYXO AI\n\n");
        b.append("An extension is one folder inside the extensions directory:\n\n");
        b.append("    <id>/\n      manifest.json\n      extension.jar\n\n");
        b.append("## manifest.json\n\n");
        b.append("- `id`: lower case letters, digits, dot, dash or underscore, 3 to 64 characters. It is the folder name and it must not change between versions.\n");
        b.append("- `name`: what the interface shows. Optional; the id is used when it is missing.\n");
        b.append("- `version`: the version you are shipping. Required.\n");
        b.append("- `apiVersion`: must be 1. Anything else is refused rather than half loaded.\n");
        b.append("- `main`: the class that implements com.ryxo.ai.ext.RyxoExtension. Required.\n");
        b.append("- `permissions`: only what you need. The known permissions are ");
        int i = 0;
        for (String p : ExtensionManager.KNOWN_PERMISSIONS) {
            if (i++ > 0) b.append(", ");
            b.append('`').append(p).append('`');
        }
        b.append(". An unknown permission is refused.\n");
        b.append("- `description` and `author`: shown in the extensions page.\n\n");
        b.append("## Installing\n\n");
        b.append("Point the app at the folder. It is checked before anything is copied: a missing manifest, a bad id, a missing jar, an unknown permission or the wrong apiVersion each come back as a plain sentence, and nothing is installed. Installing does not enable: enabling is a separate step and it is the user's decision.\n\n");
        b.append("## Switching off\n\n");
        b.append("Disable or remove an extension from the extensions page. If an extension stops the app from starting, safe mode switches all of them off at once and leaves the folders in place.\n");
        return b.toString();
    }

    /** Writes the guide to a file and returns where it went. */
    public static Path writeGuide(Path into) throws IOException {
        Files.createDirectories(into);
        Path out = into.resolve("extension-guide.md");
        Util.writeText(out, guide());
        return out;
    }
}
