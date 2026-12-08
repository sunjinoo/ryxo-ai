package com.ryxo.ai.docs;

import com.ryxo.ai.core.Util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

/** Plain text and text-shaped formats. */
public final class TextReader implements DocumentReader {
    private static final String[] EXT = {".txt", ".md", ".markdown", ".csv", ".tsv", ".json", ".xml", ".log", ".html", ".htm", ".java", ".js", ".py", ".css", ".yml", ".yaml", ".ini", ".sql", ".sh"};

    @Override public String name() { return "text"; }

    @Override
    public boolean supports(Path file) {
        String n = file.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String e : EXT) if (n.endsWith(e)) return true;
        return false;
    }

    @Override
    public String read(Path file) throws IOException {
        return Util.readText(file);
    }
}
