package com.nothing.dumb.launcher;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds icon pack apps (Play Store packs like Whicons/Minma ship a
 * res/xml/appfilter.xml mapping component -> drawable name) and loads
 * their drawables for our grid.
 */
public final class IconPacks {

    public static class Pack {
        public final String pkg;
        public final String label;

        Pack(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    private IconPacks() {
    }

    /** Call off the main thread. */
    public static List<Pack> find(Context c) {
        PackageManager pm = c.getPackageManager();
        List<Pack> out = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            String pkg = ai.packageName;
            if (pkg.equals(c.getPackageName())) continue;
            try {
                String label = pm.getApplicationLabel(ai).toString();
                String low = (pkg + " " + label).toLowerCase();
                boolean looksLikePack = low.contains("iconpack") || low.contains("icon pack")
                        || low.contains("icons");
                boolean hasAppfilter = false;
                try {
                    Resources r = pm.getResourcesForApplication(ai);
                    hasAppfilter = r.getIdentifier("appfilter", "xml", pkg) != 0;
                } catch (Exception ignored) {
                }
                if (hasAppfilter || looksLikePack) {
                    out.add(new Pack(pkg, label));
                }
            } catch (Exception ignored) {
            }
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    /** Call off the main thread. Maps app package name -> drawable resource name. */
    public static Map<String, String> loadAppfilter(Context c, String packPkg) {
        Map<String, String> map = new HashMap<>();
        try {
            PackageManager pm = c.getPackageManager();
            Resources r = pm.getResourcesForApplication(packPkg);
            int id = r.getIdentifier("appfilter", "xml", packPkg);
            if (id == 0) return map;
            XmlPullParser p = r.getXml(id);
            int type = p.getEventType();
            while (type != XmlPullParser.END_DOCUMENT) {
                if (type == XmlPullParser.START_TAG && "item".equals(p.getName())) {
                    String comp = p.getAttributeValue(null, "component");
                    String draw = p.getAttributeValue(null, "drawable");
                    if (comp != null && draw != null) {
                        // comp looks like "ComponentInfo{com.pkg/com.pkg.Activity}"
                        int a = comp.indexOf('{');
                        int b = comp.indexOf('/');
                        if (a >= 0 && b > a) {
                            map.put(comp.substring(a + 1, b), draw);
                        }
                    }
                }
                type = p.next();
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    /** Call off the main thread. Returns null if the pack has no such drawable. */
    public static Bitmap packIcon(Context c, String packPkg,
            String drawableName, int size, boolean mono) {
        try {
            PackageManager pm = c.getPackageManager();
            Resources r = pm.getResourcesForApplication(packPkg);
            int id = r.getIdentifier(drawableName, "drawable", packPkg);
            if (id == 0) id = r.getIdentifier(drawableName, "mipmap", packPkg);
            if (id == 0) return null;
            Drawable d = r.getDrawable(id);
            return IconUtil.render(d, size, mono);
        } catch (Exception e) {
            return null;
        }
    }
}
