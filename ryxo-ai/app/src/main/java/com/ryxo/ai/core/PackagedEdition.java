package com.ryxo.ai.core;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

/**
 * The edition a package was built as, read from the stamp that sits next to the application jar.
 *
 * <p>A package knows what it is: {@code packaging/build-edition.sh} writes {@code edition.txt} and
 * {@code edition.json} beside the jar. That stamp decides the edition, so an Infinity package started against a data
 * folder that an older Lite run left behind still runs, and presents itself, as Infinity. Only a build with no stamp
 * at all, which is a development checkout, falls back to the edition named in the user's settings.
 */
public final class PackagedEdition {

    private PackagedEdition() { }

    /**
     * The release this package came from, from the release.txt beside it, or "" when there is none.
     *
     * The version number is the application's own; the release tag is the download a person actually took, and a
     * folder cannot otherwise be matched to one.
     */
    public static String release(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) return "";
        Path txt = dir.resolve("release.txt");
        if (!Files.isRegularFile(txt)) return "";
        try {
            String v = Util.readText(txt).trim();
            return "unspecified".equals(v) ? "" : v;
        } catch (Exception e) {
            return "";
        }
    }

    /** The release tag for the running build, or "" when this build has none. */
    public static String releaseForThisBuild() {
        return release(installDir());
    }

    /** The edition named by the stamp in {@code dir}, or null when there is no readable stamp there. */
    public static String read(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) return null;
        Path txt = dir.resolve("edition.txt");
        if (Files.isRegularFile(txt)) {
            try {
                for (String line : Util.readText(txt).split("\\R")) {
                    int eq = line.indexOf('=');
                    if (eq > 0 && "edition".equals(line.substring(0, eq).trim())) {
                        String v = line.substring(eq + 1).trim();
                        if (!v.isEmpty()) return v;
                    }
                }
            } catch (Exception e) {
                Log.warn("edition", "edition.txt unreadable: " + e.getMessage());
            }
        }
        Path json = dir.resolve("edition.json");
        if (Files.isRegularFile(json)) {
            try {
                Map<String, Object> o = Json.parseObject(Util.readText(json));
                String v = Json.str(o.get("edition"), "");
                if (!v.isEmpty()) return v;
            } catch (Exception e) {
                Log.warn("edition", "edition.json unreadable: " + e.getMessage());
            }
        }
        return null;
    }

    /** The stamp of the running build, or null when this is a development checkout with no package around it. */
    public static String read() {
        return read(installDir());
    }

    /** The package's answer when there is one, otherwise what the settings say. */
    public static String choose(String packaged, String fromSettings) {
        return packaged != null && !packaged.isEmpty() ? packaged : fromSettings;
    }

    /** The folder the running classes came from: the jar's folder, or the classes folder while developing. */
    public static Path installDir() {
        try {
            URL loc = PackagedEdition.class.getProtectionDomain().getCodeSource().getLocation();
            if (loc == null) return null;
            Path p = Paths.get(loc.toURI());
            return Files.isDirectory(p) ? p : p.getParent();
        } catch (Exception e) {
            return null;
        }
    }
}
