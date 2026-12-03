package com.nothing.dumb.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

/**
 * Makes the music player controllable from outside the launcher:
 *
 * - a MediaSession, so earbud / headset / Bluetooth buttons reach the player
 *   (play-pause, next, previous; a headset button taps once = play/pause,
 *   twice = next, three times = previous)
 * - a media notification with previous / play-pause / next buttons, shown in
 *   the system shade and in the launcher's own notification center
 * - a foreground service while playing (see PlaybackService), so Android
 *   does not kill the process and the music with it
 *
 * MusicView owns the MediaPlayer and tells this class what is going on
 * through update() and stop(); button presses come back through Callbacks,
 * always on the main thread.
 */
final class MediaControls {

    interface Callbacks {
        void onPlay();

        void onPause();

        void onNext();

        void onPrev();

        void onStop();

        void onSeekTo(long ms);
    }

    static final int NOTIF_ID = 4117;
    static final String CHANNEL = "playback";

    private static final String ACT_TOGGLE =
            "com.nothing.dumb.launcher.action.MEDIA_TOGGLE";
    private static final String ACT_NEXT =
            "com.nothing.dumb.launcher.action.MEDIA_NEXT";
    private static final String ACT_PREV =
            "com.nothing.dumb.launcher.action.MEDIA_PREV";
    private static final long CLICK_WINDOW_MS = 350;

    /** The notification PlaybackService shows while it is in the foreground. */
    static volatile Notification current;
    /** Read by PlaybackService when it starts: should it stay foreground? */
    static volatile boolean playingNow = false;

    private final Context ctx;
    private final Callbacks cb;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final NotificationManager nm;
    private final MediaSession session;
    private boolean lastPlaying = false;
    private boolean released = false;
    private int clicks = 0;

    MediaControls(Context context, Callbacks callbacks) {
        ctx = context.getApplicationContext();
        cb = callbacks;
        nm = (NotificationManager) ctx.getSystemService(
                Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL,
                "Music playback", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);

        session = new MediaSession(ctx, "NothingDumbMusic");
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                cb.onPlay();
            }

            @Override
            public void onPause() {
                cb.onPause();
            }

            @Override
            public void onSkipToNext() {
                cb.onNext();
            }

            @Override
            public void onSkipToPrevious() {
                cb.onPrev();
            }

            @Override
            public void onStop() {
                cb.onStop();
            }

            @Override
            public void onSeekTo(long pos) {
                cb.onSeekTo(pos);
            }

            @Override
            public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
                return handleButton(mediaButtonIntent);
            }
        }, main);

        IntentFilter f = new IntentFilter();
        f.addAction(ACT_TOGGLE);
        f.addAction(ACT_NEXT);
        f.addAction(ACT_PREV);
        ctx.registerReceiver(receiver, f);
    }

    // ------------------------------------------------------------ updates

    /** Call whenever the track, the play state or the position changes. */
    void update(String title, String artist, long durationMs,
            long positionMs, boolean playing) {
        if (released) return;
        lastPlaying = playing;
        playingNow = playing;
        String t = (title == null || title.isEmpty()) ? "Unknown" : title;
        String a = (artist == null) ? "" : artist;

        MediaMetadata.Builder md = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, t)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, a);
        if (durationMs > 0) {
            md.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs);
        }
        session.setMetadata(md.build());

        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY
                        | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackState.ACTION_STOP
                        | PlaybackState.ACTION_SEEK_TO)
                .setState(playing ? PlaybackState.STATE_PLAYING
                                : PlaybackState.STATE_PAUSED,
                        Math.max(0, positionMs), playing ? 1f : 0f,
                        SystemClock.elapsedRealtime())
                .build());
        session.setActive(true);

        Notification n = buildNotification(t, a, playing);
        current = n;
        if (playing) {
            enterForeground(n);
        } else {
            leaveForeground();
            nm.notify(NOTIF_ID, n);   // paused: normal, dismissible notification
        }
    }

    /** Playback ended or was stopped: remove the notification and session. */
    void stop() {
        if (released) return;
        lastPlaying = false;
        playingNow = false;
        try {
            session.setPlaybackState(new PlaybackState.Builder()
                    .setState(PlaybackState.STATE_STOPPED, 0, 0f,
                            SystemClock.elapsedRealtime())
                    .build());
            session.setActive(false);
        } catch (Exception ignored) {
        }
        current = null;
        PlaybackService svc = PlaybackService.instance;
        if (svc != null) svc.shutdown();
        nm.cancel(NOTIF_ID);
    }

    /** Final cleanup when the launcher activity is destroyed. */
    void release() {
        if (released) return;
        stop();
        released = true;
        main.removeCallbacks(clickRun);
        try {
            ctx.unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }
        try {
            session.release();
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------ foreground

    private void enterForeground(Notification n) {
        PlaybackService svc = PlaybackService.instance;
        if (svc != null && svc.isForeground()) {
            nm.notify(NOTIF_ID, n);   // just refresh the text / buttons
            return;
        }
        try {
            ctx.startForegroundService(new Intent(ctx, PlaybackService.class));
        } catch (Exception e) {
            // could not start the service (system restriction): the
            // notification and the media buttons still work
            nm.notify(NOTIF_ID, n);
        }
    }

    private void leaveForeground() {
        PlaybackService svc = PlaybackService.instance;
        if (svc != null) svc.demote();
    }

    /** Minimal notification, only used if the service starts without one. */
    static Notification placeholder(Context c) {
        return new Notification.Builder(c, CHANNEL)
                .setSmallIcon(Icon.createWithResource("android",
                        android.R.drawable.ic_media_play))
                .setContentTitle("Music")
                .build();
    }

    // ----------------------------------------------------- notification

    private Notification buildNotification(String title, String artist,
            boolean playing) {
        PendingIntent open = PendingIntent.getActivity(ctx, 0,
                new Intent(ctx, LauncherActivity.class).addFlags(
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                                | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = new Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(Icon.createWithResource("android",
                        playing ? android.R.drawable.ic_media_play
                                : android.R.drawable.ic_media_pause))
                .setContentTitle(title)
                .setContentText(artist)
                .setContentIntent(open)
                .setOngoing(playing)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT);
        b.addAction(action(android.R.drawable.ic_media_previous,
                "Previous", ACT_PREV, 1));
        b.addAction(action(playing ? android.R.drawable.ic_media_pause
                        : android.R.drawable.ic_media_play,
                playing ? "Pause" : "Play", ACT_TOGGLE, 2));
        b.addAction(action(android.R.drawable.ic_media_next,
                "Next", ACT_NEXT, 3));
        b.setStyle(new Notification.MediaStyle()
                .setMediaSession(session.getSessionToken())
                .setShowActionsInCompactView(0, 1, 2));
        return b.build();
    }

    private Notification.Action action(int iconRes, String label,
            String act, int requestCode) {
        Intent i = new Intent(act).setPackage(ctx.getPackageName());
        PendingIntent pi = PendingIntent.getBroadcast(ctx, requestCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(
                Icon.createWithResource("android", iconRes), label, pi)
                .build();
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (ACT_TOGGLE.equals(a)) {
                if (lastPlaying) cb.onPause();
                else cb.onPlay();
            } else if (ACT_NEXT.equals(a)) {
                cb.onNext();
            } else if (ACT_PREV.equals(a)) {
                cb.onPrev();
            }
        }
    };

    // ------------------------------------------------- headset buttons

    /** Handles earbud / headset / Bluetooth media buttons. */
    private boolean handleButton(Intent intent) {
        if (intent == null
                || !Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) {
            return false;
        }
        KeyEvent ev = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (ev == null) return false;
        // act once per press (key down), swallow key-up and auto-repeat
        if (ev.getAction() != KeyEvent.ACTION_DOWN
                || ev.getRepeatCount() > 0) {
            return true;
        }
        switch (ev.getKeyCode()) {
            case KeyEvent.KEYCODE_HEADSETHOOK:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                click();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                cb.onPlay();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                cb.onPause();
                return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                cb.onNext();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                cb.onPrev();
                return true;
            case KeyEvent.KEYCODE_MEDIA_STOP:
                cb.onStop();
                return true;
            default:
                return false;
        }
    }

    /** Counts quick headset-button taps: 1 = play/pause, 2 = next, 3 = previous. */
    private void click() {
        clicks++;
        main.removeCallbacks(clickRun);
        main.postDelayed(clickRun, CLICK_WINDOW_MS);
    }

    private final Runnable clickRun = new Runnable() {
        @Override
        public void run() {
            int n = clicks;
            clicks = 0;
            if (n == 1) {
                if (lastPlaying) cb.onPause();
                else cb.onPlay();
            } else if (n == 2) {
                cb.onNext();
            } else if (n >= 3) {
                cb.onPrev();
            }
        }
    };
}
