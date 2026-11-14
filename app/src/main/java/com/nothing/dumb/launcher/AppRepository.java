package com.nothing.dumb.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Loads the list of launchable apps from the system. */
public final class AppRepository {

    private AppRepository() {
    }

    /** Call off the main thread. Excludes the launcher itself. */
    public static List<AppInfo> loadApps(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(main, 0);

        List<AppInfo> apps = new ArrayList<>();
        String self = c.getPackageName();
        for (ResolveInfo ri : infos) {
            if (self.equals(ri.activityInfo.packageName)) continue;
            String label = ri.loadLabel(pm).toString();
            apps.add(new AppInfo(ri.activityInfo.packageName, label, ri.loadIcon(pm)));
        }
        Collections.sort(apps, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return apps;
    }
}
