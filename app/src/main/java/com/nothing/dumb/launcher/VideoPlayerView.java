package com.nothing.dumb.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Built-in video app:
 *   list of camera videos (name + length), center plays one on a
 *   letterboxed surface, center pauses/resumes, left/right seek 5 s,
 *   back stops back to the list.
 */
public class VideoPlayerView extends FrameLayout implements
        LocalApps.Local, LocalApps.LocalExtras {

    private static final int LIST_ROWS = 7, ROW_H = 30, HEADER_H = 34;
    private static final int REQ_PERM = 2400;

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SurfaceView surface;
    private final android.graphics.Paint iconPaint =
            new android.graphics.Paint(
                    android.graphics.Paint.FILTER_BITMAP_FLAG);

    private static class Vid {
        String path, name;
        long duration;
    }

    private List<Vid> vids = new ArrayList<>();
    private int sel = 0, scroll = 0;
    private boolean playing = false;
    private int playIdx = -1;
    private MediaPlayer player;
    private AudioManager audio;
    private boolean loaded = false;
    private boolean requested = false;

    public VideoPlayerView(Context c) {
        this(c, null);
    }

    public VideoPlayerView(Context c, AttributeSet a) {
        super(c, a);
        setWillNotDraw(false);   // we draw the list UI ourselves
        surface = new SurfaceView(c);
        addView(surface, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        surface.setVisibility(GONE);
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format,
                    int width, int height) {
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                stopPlayback();
            }
        });
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    }

    @Override
    public void setOnClose(Runnable r) {
        onClose = r;
    }

    private boolean hasPermission() {
        return getContext().checkSelfPermission(
                android.Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void open() {
        setVisibility(VISIBLE);
        if (hasPermission()) {
            if (!loaded) loadVideos();
        } else if (!requested) {
            requested = true;
            try {
                ((Activity) getContext()).requestPermissions(new String[]{
                        android.Manifest.permission.READ_EXTERNAL_STORAGE},
                        REQ_PERM);
            } catch (Exception e) {
                Toast.makeText(getContext(), "No permission dialog",
                        Toast.LENGTH_SHORT).show();
            }
        }
        invalidate();
    }

    @Override
    public void close() {
        stopPlayback();
        surface.setVisibility(GONE);
        setVisibility(GONE);
    }

    @Override
    public void onPermissionsResult(boolean granted) {
        if (granted) {
            loadVideos();
        } else {
            Toast.makeText(getContext(), "Videos access denied",
                    Toast.LENGTH_SHORT).show();
            invalidate();
        }
    }

    @Override
    public void onActivityDestroy() {
        stopPlayback();
    }

    private void loadVideos() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Vid> list = new ArrayList<>();
                try {
                    Cursor cur = getContext().getContentResolver().query(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            new String[]{
                                    MediaStore.Video.Media.DISPLAY_NAME,
                                    MediaStore.Video.Media.DURATION,
                                    MediaStore.Video.Media.DATA},
                            null, null,
                            MediaStore.Video.Media.DATE_ADDED + " DESC");
                    if (cur != null) {
                        while (cur.moveToNext()) {
                            Vid v = new Vid();
                            v.name = cur.getString(0);
                            v.duration = cur.getLong(1);
                            v.path = cur.getString(2);
                            if (v.name != null && v.path != null) {
                                list.add(v);
                            }
                        }
                        cur.close();
                    }
                } catch (Exception ignored) {
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        vids = list;
                        loaded = true;
                        sel = 0;
                        scroll = 0;
                        invalidate();
                    }
                });
            }
        }).start();
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        if (playing) return playKey(keyCode, event);
        if (event.getRepeatCount() > 0) return true;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (sel > 0) {
                    sel--;
                    if (sel < scroll) scroll = sel;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (sel < vids.size() - 1) {
                    sel++;
                    if (sel >= scroll + LIST_ROWS) {
                        scroll = sel - LIST_ROWS + 1;
                    }
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (sel < vids.size()) {
                    play(sel);
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_MENU:
                if (onClose != null) onClose.run();
                return true;
        }
        return true;
    }

    /** Keys while a video plays. */
    private boolean playKey(int keyCode, KeyEvent event) {
        if (event.getRepeatCount() > 0) return true;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                togglePause();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                seek(-5000);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                seek(5000);
                return true;
            case KeyEvent.KEYCODE_BACK:
                stopPlayback();
                playing = false;
                playIdx = -1;
                surface.setVisibility(GONE);
                invalidate();
                return true;
            case KeyEvent.KEYCODE_MENU:
                stopPlayback();
                if (onClose != null) onClose.run();
                return true;
        }
        return true;
    }

    // ---------------------------------------------------------------- playback

    private boolean focusGranted() {
        try {
            return audio.requestAudioFocus(null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Exception e) {
            return true;
        }
    }

    private void play(final int index) {
        stopPlayback();
        if (!focusGranted()) return;
        playIdx = index;
        playing = true;
        surface.setVisibility(VISIBLE);
        player = new MediaPlayer();
        try {
            player.setDataSource(vids.get(index).path);
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setDisplay(surface.getHolder());
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    sizeSurface(mp.getVideoWidth(), mp.getVideoHeight());
                    mp.start();
                }
            });
            player.setOnCompletionListener(
                    new MediaPlayer.OnCompletionListener() {
                        @Override
                        public void onCompletion(MediaPlayer mp) {
                            stopPlayback();
                            playing = false;
                            playIdx = -1;
                            surface.setVisibility(GONE);
                            invalidate();
                        }
                    });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    Toast.makeText(getContext(), "CANT PLAY VIDEO",
                            Toast.LENGTH_SHORT).show();
                    stopPlayback();
                    playing = false;
                    playIdx = -1;
                    surface.setVisibility(GONE);
                    invalidate();
                    return true;
                }
            });
            player.prepareAsync();
        } catch (Exception e) {
            Toast.makeText(getContext(), "CANT PLAY VIDEO",
                    Toast.LENGTH_SHORT).show();
            stopPlayback();
            playing = false;
            playIdx = -1;
            surface.setVisibility(GONE);
        }
        invalidate();
    }

    /** Fits the surface to the video aspect, centered on screen. */
    private void sizeSurface(int vw, int vh) {
        if (vw <= 0 || vh <= 0) return;
        int W = getWidth(), H = getHeight();
        float scale = Math.min(W / (float) vw, H / (float) vh);
        int w = Math.round(vw * scale);
        int h = Math.round(vh * scale);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.leftMargin = (W - w) / 2;
        lp.topMargin = (H - h) / 2;
        surface.setLayoutParams(lp);
    }

    private void togglePause() {
        try {
            if (player != null) {
                if (player.isPlaying()) player.pause();
                else player.start();
            }
        } catch (Exception ignored) {
        }
    }

    private void seek(int deltaMs) {
        try {
            if (player != null) {
                int pos = player.getCurrentPosition() + deltaMs;
                player.seekTo(Math.max(0, pos));
            }
        } catch (Exception ignored) {
        }
    }

    private void stopPlayback() {
        try {
            if (player != null) {
                player.stop();
                player.release();
                player = null;
            }
        } catch (Exception ignored) {
        }
        player = null;
        try {
            audio.abandonAudioFocus(null);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- draw

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        if (playing) return;   // the surface shows the video
        c.drawBitmap(Ui.background(W, H), 0, 0, null);

        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("VIDEO", W / 2f, 20, th);
        Ui.dottedLine(c, 6, 28, W - 6, 28, Ui.DIM);

        if (vids.isEmpty()) {
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText(loaded ? "NO VIDEOS" : "LOADING...", W / 2f, 160, d);
            Ui.softkeyBar(c, W, H, "", "");
            return;
        }

        for (int i = scroll; i < vids.size() && i < scroll + LIST_ROWS; i++) {
            float y = HEADER_H + (i - scroll) * ROW_H;
            boolean focused = (i == sel);
            if (focused) {
                c.drawRect(0, y, W, y + ROW_H, Ui.fill(Ui.FG));
            } else {
                Ui.dottedLine(c, 6, y, W - 6, y, 0xFF333333);
            }
            Paint tp = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
            tp.setTextAlign(Paint.Align.LEFT);
            String label = vids.get(i).name;
            if (tp.measureText(label) > W - 70) {
                while (label.length() > 1
                        && tp.measureText(label + "\u2026") > W - 70) {
                    label = label.substring(0, label.length() - 1);
                }
                label = label + "\u2026";
            }
            c.drawText(label, 10, y + 20, tp);
            long dur = vids.get(i).duration;
            if (dur > 0) {
                int s = (int) (dur / 1000);
                Paint dp = Ui.text(9, focused ? Ui.BG : Ui.DIM, null);
                dp.setTextAlign(Paint.Align.RIGHT);
                c.drawText(String.format(java.util.Locale.US, "%d:%02d",
                                s / 60, s % 60),
                        W - 8, y + 20, dp);
            }
        }
        Ui.softkeyBar(c, W, getHeight(), "", "");
    }
}
