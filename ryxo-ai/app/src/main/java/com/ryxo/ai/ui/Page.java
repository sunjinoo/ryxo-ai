package com.ryxo.ai.ui;

import javafx.scene.layout.Region;

/**
 * A page of the window.
 *
 * <p>Pages are built by name through {@link Pages}, not with {@code new}, so an edition's package can leave out a
 * page it does not carry and the application still starts. A page class that is not in the jar is simply absent.
 */
public interface Page {

    Region build();

    void refresh();
}
