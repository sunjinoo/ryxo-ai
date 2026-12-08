package com.ryxo.ai.docs;

import java.io.IOException;
import java.nio.file.Path;

/** A reader for one family of files. A format is only listed as supported when a reader here really handles it. */
public interface DocumentReader {
    String name();

    boolean supports(Path file);

    String read(Path file) throws IOException;
}
