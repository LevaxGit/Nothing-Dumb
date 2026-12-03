package com.nothing.dumb.launcher;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/**
 * Keeps the launcher process alive while music plays. It holds no player of
 * its own: the MediaPlayer lives in MusicView, and MediaControls decides when
 * this service enters and leaves the foreground (with the media notification).
 */
public class PlaybackService extends Service {

    static volatile PlaybackService instance;

    private volatile boolean foreground = false;

    boolean isForeground() {
        return foreground;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = MediaControls.current;
        if (n == null) n = MediaControls.placeholder(this);
        // must be called soon after startForegroundService()
        startForeground(MediaControls.NOTIF_ID, n);
        foreground = true;
        if (!MediaControls.playingNow) {
            // playback already paused or stopped while we were starting
            foreground = false;
            stopForeground(MediaControls.current == null);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    /** Paused: leave the foreground but keep the notification. */
    void demote() {
        foreground = false;
        stopForeground(false);
        stopSelf();
    }

    /** Stopped: leave the foreground and remove the notification. */
    void shutdown() {
        foreground = false;
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
