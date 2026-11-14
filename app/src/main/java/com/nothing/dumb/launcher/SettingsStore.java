package com.nothing.dumb.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;

/** Small persistent settings store for launcher options. */
public final class SettingsStore {

    private static final String PREFS = "nothing_dumb";
    private static final String KEY_ICON_MONO = "icon_monochrome";
    private static final String KEY_ORDER = "app_order";
    private static final String KEY_WALLPAPER = "wallpaper";
    private static final String KEY_ICON_PACK = "icon_pack";

    private SettingsStore() {
    }

    /** true = white monochrome icons, false = original colored icons. */
    public static boolean monochromeIcons(Context c) {
        return prefs(c).getBoolean(KEY_ICON_MONO, true);
    }

    public static void setMonochromeIcons(Context c, boolean mono) {
        prefs(c).edit().putBoolean(KEY_ICON_MONO, mono).apply();
    }

    /** Saved grid order as a comma-separated package name list. */
    public static List<String> getAppOrder(Context c) {
        String s = prefs(c).getString(KEY_ORDER, null);
        List<String> out = new ArrayList<>();
        if (s != null && !s.isEmpty()) {
            for (String p : s.split(",")) out.add(p);
        }
        return out;
    }

    public static void setAppOrder(Context c, List<String> order) {
        prefs(c).edit().putString(KEY_ORDER, TextUtils.join(",", order)).apply();
    }

    /** 0 = black, 1 = dark gray, 2 = dot grid. */
    public static int wallpaper(Context c) {
        return prefs(c).getInt(KEY_WALLPAPER, 0);
    }

    public static void setWallpaper(Context c, int id) {
        prefs(c).edit().putInt(KEY_WALLPAPER, id).apply();
    }

    /** Package name of the selected icon pack, or "" for none. */
    public static String iconPack(Context c) {
        return prefs(c).getString(KEY_ICON_PACK, "");
    }

    public static void setIconPack(Context c, String pkg) {
        prefs(c).edit().putString(KEY_ICON_PACK, pkg).apply();
    }

    /** Wipes every saved launcher setting (order, pack, wallpaper, style). */
    public static void reset(Context c) {
        prefs(c).edit().clear().apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
