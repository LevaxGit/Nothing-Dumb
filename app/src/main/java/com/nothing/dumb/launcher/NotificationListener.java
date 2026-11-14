package com.nothing.dumb.launcher;

import android.app.Notification;
import android.content.Intent;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Listens to system notifications (needs "Notification access" granted by
 * the user), feeds the in-memory NotifStore, and notifies the launcher via
 * an app-internal broadcast (dot banner + notification center refresh).
 */
public class NotificationListener extends NotificationListenerService {

    public static final String ACTION_POSTED = "com.nothing.dumb.launcher.NOTIF_POSTED";
    public static final String ACTION_CHANGED = "com.nothing.dumb.launcher.NOTIF_CHANGED";
    public static final String EXTRA_LABEL = "label";

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;
        String pkg = sbn.getPackageName();
        if (pkg == null || pkg.equals(getPackageName())) return;

        String label = pkg;
        try {
            label = getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Exception ignored) {
        }

        String title = null, text = null;
        Notification n = sbn.getNotification();
        Bundle ex = (n == null) ? null : n.extras;
        if (ex != null) {
            title = charSeq(ex.getCharSequence(Notification.EXTRA_TITLE));
            text = charSeq(ex.getCharSequence(Notification.EXTRA_TEXT));
        }
        if (title == null && n != null) title = charSeq(n.tickerText);
        if (title == null) title = label;

        NotifStore.upsert(new NotifStore.Item(
                sbn.getKey(), pkg, label, title, text, sbn.getPostTime()));

        Intent i = new Intent(ACTION_POSTED);
        i.setPackage(getPackageName());
        i.putExtra(EXTRA_LABEL, label);
        sendBroadcast(i);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        NotifStore.remove(sbn.getKey());
        Intent i = new Intent(ACTION_CHANGED);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }

    private static String charSeq(CharSequence cs) {
        return (cs == null) ? null : cs.toString();
    }
}
