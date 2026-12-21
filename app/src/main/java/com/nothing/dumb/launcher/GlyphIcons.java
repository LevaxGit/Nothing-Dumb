package com.nothing.dumb.launcher;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * The "Nothing glyph" icon set: 32x32 white glyphs bundled in
 * assets/glyphs (made by tools/make_glyphs.py from the icon pack).
 *
 * Used in the Monochrome icon style: built-in apps, the firmware shortcut
 * tiles (camera, gallery, calendar) and well-known installed apps are drawn
 * with these. Anything without a glyph falls back to the previous icon, so
 * unknown apps still get their own silhouette.
 *
 * To change which glyph an app uses, edit the tables below. The glyph keys
 * are the file names in assets/glyphs, without ".png".
 */
final class GlyphIcons {

    private GlyphIcons() {}

    private static AssetManager assets;
    private static final Map<String, Bitmap> CACHE = new HashMap<>();

    /** Exact package name -> glyph key. Checked first. */
    private static final Map<String, String> EXACT = new HashMap<>();
    /** Package-name fragment -> glyph key. Checked in order if no exact match. */
    private static final String[][] KEYWORDS = {
            {"calculator", "calculator"},
            {"clock", "clock"},
            {"calendar", "calendar"},
            {"camera", "camera"},
            {"contacts", "contacts"},
            {"dialer", "phone"},
            {"incallui", "phone"},
            {"messaging", "message"},
            {".mms", "message"},
            {"gallery", "image"},
            {"settings", "settings"},
            {"documentsui", "files"},
            {"downloads", "download"},
            {"recorder", "voice_recorder"},
            {"weather", "weather"},
            {"translate", "translate"},
            {"notes", "notes"},
    };

    static {
        String[][] exact = {
                {"com.android.chrome", "chrome"},
                {"com.chrome.beta", "chrome"},
                {"com.chrome.dev", "chrome"},
                {"org.chromium.chrome", "chrome"},
                {"com.whatsapp", "whatsapp"},
                {"com.whatsapp.w4b", "whatsapp"},
                {"org.telegram.messenger", "telegram"},
                {"org.telegram.plus", "telegram"},
                {"org.thunderdog.challegram", "telegram"},
                {"com.discord", "discord"},
                {"com.instagram.android", "instagram"},
                {"com.spotify.music", "spotify"},
                {"com.google.android.youtube", "youtube"},
                {"com.netflix.mediaclient", "netflix"},
                {"com.reddit.frontpage", "reddit"},
                {"com.zhiliaoapp.musically", "tiktok"},
                {"com.ss.android.ugc.trill", "tiktok"},
                {"com.snapchat.android", "snapchat"},
                {"com.pinterest", "pinterest"},
                {"com.linkedin.android", "linkedin"},
                {"com.twitter.android", "x"},
                {"com.google.android.gm", "gmail"},
                {"com.google.android.apps.maps", "maps"},
                {"com.google.android.apps.docs", "drive"},
                {"com.android.vending", "play_store"},
                {"com.google.android.apps.photos", "photos"},
                {"com.google.android.keep", "notes"},
                {"com.google.android.apps.nbu.files", "files"},
        };
        for (String[] e : exact) EXACT.put(e[0], e[1]);
    }

    /** Call once at startup so the glyphs can be loaded from assets. */
    static void init(Context c) {
        assets = c.getApplicationContext().getAssets();
    }

    /** The 32x32 glyph for a key, or null if there is no such file. */
    static synchronized Bitmap get(String key) {
        if (key == null || assets == null) return null;
        if (CACHE.containsKey(key)) return CACHE.get(key);
        Bitmap b = null;
        try (InputStream in = assets.open("glyphs/" + key + ".png")) {
            b = BitmapFactory.decodeStream(in);
        } catch (Exception ignored) {
        }
        CACHE.put(key, b);   // also remembers misses
        return b;
    }

    /** Built-in apps. Music keeps its drawn icon. */
    static Bitmap forLocal(String localId) {
        if (localId == null) return null;
        switch (localId) {
            case LocalApps.CALCULATOR:
                return get("calculator");
            case LocalApps.NOTES:
                return get("notes");
            case LocalApps.TASKS:
                return get("tasks");
            case LocalApps.SNAKE:
                return get("snake");
            case LocalApps.VIDEO:
                return get("video");
            case LocalApps.OTHER:
                return get("other_apps");
            case LocalApps.CONTACTS:
                return get("contacts");
            case LocalApps.CALLLOG:
                return get("phone");
            case LocalApps.PHOTOS:
                return get("image");
            case LocalApps.CLOCK:
                return get("clock");
            case LocalApps.WEATHER:
                return get("weather");
            default:
                return null;
        }
    }

    /** Firmware shortcut tiles (see AppInfo.sysKind). */
    static Bitmap forKind(String kind) {
        if (kind == null) return null;
        switch (kind) {
            case "camera":
                return get("camera");
            case "gallery":
                return get("photos");
            case "calendar":
                return get("calendar");
            default:
                return null;   // "video" keeps the drawn Video icon
        }
    }

    /** Installed apps, matched by package name. Null = no glyph for it. */
    static Bitmap forPackage(String pkg) {
        if (pkg == null) return null;
        String key = EXACT.get(pkg);
        if (key == null) {
            String p = pkg.toLowerCase(java.util.Locale.ROOT);
            for (String[] k : KEYWORDS) {
                if (p.contains(k[0])) {
                    key = k[1];
                    break;
                }
            }
        }
        return get(key);
    }
}
