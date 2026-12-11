package com.ryxo.ai.ui;

import javafx.scene.layout.Region;

/**
 * Builds a page from its class name so a missing page is an absent page, not a crash.
 *
 * <p>{@link #create(String)} returns null when the class is not in this build. Every caller treats null as "this
 * edition does not carry that page": no nav button, no centre node, and the window falls back to chat. Nothing in the
 * window holds a static reference to a page class, which is what makes leaving one out of the jar safe.
 */
public final class Pages {

    private Pages() {}

    /** The page, or null when this build does not include it. */
    public static Page create(String className) {
        try {
            Object instance = Class.forName(className).getDeclaredConstructor().newInstance();
            return Page.class.cast(instance);
        } catch (ClassNotFoundException e) {
            return null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot build " + className + ": " + e, e);
        }
    }

    /** Builds the page's node, or null when the page is absent. */
    public static Region node(Page page) {
        return page == null ? null : A11y.label(page.build());
    }

    /** Refreshes the page if it is in this build. */
    public static void refresh(Page page) {
        if (page != null) page.refresh();
    }
}
