package com.ryxo.ai.ext;

import java.nio.file.Path;

/** What an extension may implement. It gets a host for logging and a private data folder, nothing else. */
public interface RyxoExtension {
    String id();

    void activate(ExtensionHost host) throws Exception;

    default void deactivate() { }

    interface ExtensionHost {
        void log(String message);

        Path dataDir();
    }
}
