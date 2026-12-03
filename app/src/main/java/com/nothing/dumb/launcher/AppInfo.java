package com.nothing.dumb.launcher;

import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;

/** One launchable app in the menu grid. */
public class AppInfo {

    public final String packageName;
    public final String label;
    public final Drawable icon;

    /** Grayscale/brightened icon bitmap, generated once on load. */
    public Bitmap monoIcon;

    /** Optional: exact activity to launch (resolved firmware shortcuts). */
    public String component;

    /**
     * Firmware shortcut role ("camera", "gallery", "video", "calendar"),
     * null for ordinary apps. Used to draw a matching dot-matrix icon.
     */
    public String sysKind;

    public AppInfo(String packageName, String label, Drawable icon) {
        this.packageName = packageName;
        this.label = label;
        this.icon = icon;
    }

    /** Uppercase title for the grid header (S30 style). */
    public String title() {
        return label.toUpperCase(java.util.Locale.US);
    }
}
