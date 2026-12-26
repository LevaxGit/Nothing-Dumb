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
    private static final String KEY_FAVS = "favorites";
    private static final String KEY_DUMB = "dumb_mode";
    private static final String KEY_SPEED = "speed_dial";
    private static final String KEY_HIDDEN = "hidden_apps";
    private static final String KEY_LISTVIEW = "grid_list_view";
    private static final String KEY_SCREEN_TIME = "screen_time";
    private static final String KEY_SNAKE_HIGH = "snake_high";
    private static final String KEY_WALLPAPER_STYLE = "wallpaper_style";
    private static final String KEY_TYPING_LANG = "typing_language";
    private static final String KEY_MUSIC_SORT = "music_sort";
    private static final String KEY_ADDED_SOURCES = "music_added_sources";
    private static final String KEY_INTRO_SEEN = "intro_seen";
    private static final String KEY_NAV_MODE = "nav_mode";

    /** Navigation mode: keys only, keys + touch, or touch only (except mini apps). */
    public static final int NAV_DPAD = 0;
    public static final int NAV_HYBRID = 1;
    public static final int NAV_TOUCH = 2;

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

    /** Custom wallpaper style: 0 = photo, 1 = glyph fine, 2 = medium, 3 = bold. */
    public static int wallpaperStyle(Context c) {
        return prefs(c).getInt(KEY_WALLPAPER_STYLE, 2);
    }

    public static void setWallpaperStyle(Context c, int style) {
        prefs(c).edit().putInt(KEY_WALLPAPER_STYLE, style).apply();
    }

    /** Package name of the selected icon pack, or "" for none. */
    public static String iconPack(Context c) {
        return prefs(c).getString(KEY_ICON_PACK, "");
    }

    public static void setIconPack(Context c, String pkg) {
        prefs(c).edit().putString(KEY_ICON_PACK, pkg).apply();
    }

    /** true once the first-run intro has been shown. */
    public static boolean introSeen(Context c) {
        return prefs(c).getBoolean(KEY_INTRO_SEEN, false);
    }

    public static void setIntroSeen(Context c, boolean seen) {
        prefs(c).edit().putBoolean(KEY_INTRO_SEEN, seen).apply();
    }

    /** Navigation mode: NAV_DPAD, NAV_HYBRID (default), or NAV_TOUCH. */
    public static int navMode(Context c) {
        return prefs(c).getInt(KEY_NAV_MODE, NAV_HYBRID);
    }

    public static void setNavMode(Context c, int mode) {
        prefs(c).edit().putInt(KEY_NAV_MODE, mode).apply();
    }

    /** Wipes every saved launcher setting (order, pack, wallpaper, style). */
    public static void reset(Context c) {
        prefs(c).edit().clear().apply();
    }

    /** Comma-separated favorite package names, in star order. */
    public static List<String> getFavorites(Context c) {
        String s = prefs(c).getString(KEY_FAVS, null);
        List<String> out = new ArrayList<>();
        if (s != null && !s.isEmpty()) {
            for (String p : s.split(",")) out.add(p);
        }
        return out;
    }

    public static void setFavorites(Context c, List<String> favs) {
        prefs(c).edit().putString(KEY_FAVS, TextUtils.join(",", favs)).apply();
    }

    /** Dumb mode: grid shows only favorites. */
    public static boolean dumbMode(Context c) {
        return prefs(c).getBoolean(KEY_DUMB, false);
    }

    public static void setDumbMode(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_DUMB, on).apply();
    }

    /** Speed dial: digit 2..9 -> package name. */
    public static java.util.Map<Integer, String> speedDial(Context c) {
        java.util.Map<Integer, String> m = new java.util.HashMap<>();
        String s = prefs(c).getString(KEY_SPEED, "");
        if (!s.isEmpty()) {
            for (String pair : s.split(",")) {
                String[] parts = pair.split(":", 2);
                if (parts.length == 2) {
                    try {
                        m.put(Integer.parseInt(parts[0]), parts[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return m;
    }

    public static void setSpeedDial(Context c, int digit, String pkg) {
        java.util.Map<Integer, String> m = speedDial(c);
        if (pkg == null || pkg.isEmpty()) m.remove(digit);
        else m.put(digit, pkg);
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<Integer, String> e : m.entrySet()) {
            if (sb.length() > 0) sb.append(',');
            sb.append(e.getKey()).append(':').append(e.getValue());
        }
        prefs(c).edit().putString(KEY_SPEED, sb.toString()).apply();
    }

    /** true = vertical list menu instead of the 3x4 grid. */
    public static boolean listView(Context c) {
        return prefs(c).getBoolean(KEY_LISTVIEW, false);
    }

    public static void setListView(Context c, boolean b) {
        prefs(c).edit().putBoolean(KEY_LISTVIEW, b).apply();
    }

    /** true = show "minutes used today" on the idle screen. */
    public static boolean screenTime(Context c) {
        return prefs(c).getBoolean(KEY_SCREEN_TIME, false);
    }

    public static void setScreenTime(Context c, boolean b) {
        prefs(c).edit().putBoolean(KEY_SCREEN_TIME, b).apply();
    }

    /** Snake high score. */
    public static int snakeHigh(Context c) {
        return prefs(c).getInt(KEY_SNAKE_HIGH, 0);
    }

    public static void setSnakeHigh(Context c, int v) {
        prefs(c).edit().putInt(KEY_SNAKE_HIGH, v).apply();
    }

    /** Notes typing language: 0 = English (abc), 1 = Russian (рус). */
    public static int typingLanguage(Context c) {
        return prefs(c).getInt(KEY_TYPING_LANG, 0);
    }

    public static void setTypingLanguage(Context c, int lang) {
        prefs(c).edit().putInt(KEY_TYPING_LANG, lang).apply();
    }

    /** Music library sort: 0 = title, 1 = artist, 2 = duration. */
    public static int musicSort(Context c) {
        return prefs(c).getInt(KEY_MUSIC_SORT, 0);
    }

    public static void setMusicSort(Context c, int sort) {
        prefs(c).edit().putInt(KEY_MUSIC_SORT, sort).apply();
    }

    /** File paths the user added to the music library via "Add source". */
    public static List<String> addedSources(Context c) {
        List<String> out = new ArrayList<>();
        String s = prefs(c).getString(KEY_ADDED_SOURCES, "");
        if (s != null && !s.isEmpty()) {
            for (String p : s.split("\\|")) {
                if (!p.isEmpty()) out.add(p);
            }
        }
        return out;
    }

    public static void setAddedSources(Context c, List<String> paths) {
        prefs(c).edit().putString(KEY_ADDED_SOURCES,
                TextUtils.join("|", paths)).apply();
    }

    /** Package names hidden from the grid and T9 search. */
    public static List<String> getHidden(Context c) {
        String s = prefs(c).getString(KEY_HIDDEN, null);
        List<String> out = new ArrayList<>();
        if (s != null && !s.isEmpty()) {
            for (String p : s.split(",")) out.add(p);
        }
        return out;
    }

    public static void setHidden(Context c, List<String> hidden) {
        prefs(c).edit().putString(KEY_HIDDEN, TextUtils.join(",", hidden)).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    
    private static final String KEY_IDLE_LEFT = "idle_left_pkg";
    private static final String KEY_IDLE_RIGHT = "idle_right_pkg";

    public static String idleLeftPkg(Context c) {
        return prefs(c).getString(KEY_IDLE_LEFT, LocalApps.MUSIC);
    }
    public static void setIdleLeftPkg(Context c, String pkg) {
        prefs(c).edit().putString(KEY_IDLE_LEFT, pkg).apply();
    }
    public static String idleRightPkg(Context c) {
        return prefs(c).getString(KEY_IDLE_RIGHT, LocalApps.CALCULATOR);
    }
    public static void setIdleRightPkg(Context c, String pkg) {
        prefs(c).edit().putString(KEY_IDLE_RIGHT, pkg).apply();
    }
}
