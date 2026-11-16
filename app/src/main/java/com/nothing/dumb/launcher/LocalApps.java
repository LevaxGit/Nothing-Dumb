package com.nothing.dumb.launcher;

import android.view.KeyEvent;

import java.util.List;

/**
 * Built-in apps that appear in the grid as regular entries but run as
 * views inside the launcher (no external activity). Package names use a
 * "local:" prefix so they persist through order/favorites/hidden prefs
 * like any installed app.
 */
public final class LocalApps {

    public static final String CALCULATOR = "local:calculator";
    public static final String NOTES = "local:notes";
    public static final String SNAKE = "local:snake";

    private LocalApps() {
    }

    /** Appends the built-in entries to a freshly loaded app list. */
    public static void addBuiltIns(List<AppInfo> apps) {
        apps.add(new AppInfo(CALCULATOR, "Calculator", null));
        apps.add(new AppInfo(NOTES, "Notes", null));
        apps.add(new AppInfo(SNAKE, "Snake", null));
    }

    /** true if the package belongs to a built-in app. */
    public static boolean isLocal(String pkg) {
        return pkg != null && pkg.startsWith("local:");
    }

    /**
     * Contract for a full-screen built-in app view.
     * Keys are delivered raw (with the KeyEvent, so implementations can
     * use repeat counts for holds).
     */
    public interface Local {
        void open();

        /** Hides itself (called on exit and when HOME is pressed). */
        void close();

        boolean onKey(int keyCode, KeyEvent event);

        boolean onKeyUp(int keyCode, KeyEvent event);

        /** Set by the activity; invoke to exit back to the menu. */
        void setOnClose(Runnable r);
    }
}
