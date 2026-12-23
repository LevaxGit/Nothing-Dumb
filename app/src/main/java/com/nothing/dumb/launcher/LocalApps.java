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
    public static final String TASKS = "local:tasks";
    public static final String WEATHER = "local:weather";
    public static final String SNAKE = "local:snake";
    public static final String MUSIC = "local:music";
    public static final String CONTACTS = "local:contacts";
    public static final String CALLLOG = "local:calllog";
    public static final String PHOTOS = "local:photos";
    public static final String VIDEO = "local:video";
    public static final String CLOCK = "local:clock";
    /** Pseudo-app: opens the folder of every other installed app. */
    public static final String OTHER = "local:otherapps";

    private LocalApps() {
    }

    /** Appends the built-in entries to a freshly loaded app list. */
    public static void addBuiltIns(List<AppInfo> apps) {
        apps.add(new AppInfo(CALCULATOR, "Calculator", null));
        apps.add(new AppInfo(NOTES, "Notes", null));
        apps.add(new AppInfo(TASKS, "Tasks", null));
        apps.add(new AppInfo(WEATHER, "Weather", null));
        apps.add(new AppInfo(SNAKE, "Snake", null));
        apps.add(new AppInfo(MUSIC, "Music player", null));
        apps.add(new AppInfo(CONTACTS, "Contacts", null));
        apps.add(new AppInfo(CALLLOG, "Call log", null));
        apps.add(new AppInfo(PHOTOS, "Photos", null));
        apps.add(new AppInfo(VIDEO, "Video", null));
        apps.add(new AppInfo(CLOCK, "Clock", null));
    }

    /** true if the package belongs to a built-in app. */
    public static boolean isLocal(String pkg) {
        return pkg != null && pkg.startsWith("local:");
    }

    private static final String[] PIN_ORDER = {
            CALLLOG, CONTACTS, CLOCK, PHOTOS, MUSIC, NOTES,
            VIDEO, WEATHER, CALCULATOR, TASKS, SNAKE};

    /** Fixed pinned-grid position of a built-in (999 for unknown). */
    public static int orderIndex(String pkg) {
        for (int i = 0; i < PIN_ORDER.length; i++) {
            if (PIN_ORDER[i].equals(pkg)) return i;
        }
        return 999;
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

    /**
     * Optional extras for built-ins that need runtime permissions or
     * cleanup. Implemented only by the views that need it; the activity
     * routes events via instanceof.
     */
    public interface LocalExtras {
        /** Result of the runtime permission this view requested. */
        void onPermissionsResult(boolean granted);

        /** Activity is being destroyed (release players etc.). */
        void onActivityDestroy();
    }
}
