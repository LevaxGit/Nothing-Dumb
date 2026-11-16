package com.nothing.dumb.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Built-in music player, laid out after the Nokia S30+ player but drawn
 * in the launcher's dot-matrix style:
 *
 *   MUSIC PLAYER          header + dotted rule
 *   00:11 ------- 03:50   progress line (elapsed / total)
 *   [ album art ]         dithered monochrome art (or a disc pattern)
 *   Track title
 *   Artist
 *     |<   > / ||   >|    prev / play-pause / next glyphs
 *
 * Keys:
 *   LIST: up/down browse, center = play, back = exit
 *   NOW:  center/5 = play-pause, 4/6 = prev/next track,
 *         left/right = seek +/- 5 s, up/down = volume,
 *         menu = repeat off/all/one, * = shuffle, back = list
 *
 * Music keeps playing after the view closes (real-dumbphone behavior);
 * it stops only on audio-focus loss (calls) or activity destruction.
 */
public class MusicView extends View implements LocalApps.Local, LocalApps.LocalExtras {

    private static final int ROW_H = 26, HEADER_H = 34, BAR_H = 26;
    private static final int ART_SIZE = 110;
    private static final int REQ_PERM = 2100;

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());

    /** One track from the MediaStore scan. */
    private static class Track {
        String title, artist, path;
        long duration; // ms, -1 unknown
    }

    private List<Track> tracks = new ArrayList<>();
    private int sel = 0, scroll = 0;
    private boolean showNow = false;     // now-playing screen vs list

    // playback
    private MediaPlayer player;
    private int idx = -1;                // index into tracks, -1 = stopped
    private boolean playing = false;
    private boolean resumeAfterFocus = false;
    private float volume = 1f;
    private int repeat = 0;              // 0 off, 1 all, 2 one
    private boolean shuffle = false;
    private boolean prepared = false;

    // album art (dithered monochrome), loaded per track on a thread
    private Bitmap art;
    private final java.util.Map<Long, Bitmap> artCache = new java.util.HashMap<>();

    private AudioManager audio;
    private AudioFocusRequest focusRequest;

    // ---------------------------------------------------------------- setup

    public MusicView(Context c) {
        this(c, null);
    }

    public MusicView(Context c, AttributeSet a) {
        super(c, a);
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
        audio = (AudioManager) getContext()
                .getSystemService(Context.AUDIO_SERVICE);
        getContext().registerReceiver(noisyReceiver,
                new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        if (hasPermission()) {
            loadTracks();
        } else {
            try {
                Activity act = (Activity) getContext();
                act.requestPermissions(new String[]{
                        android.Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
            } catch (Exception e) {
                Toast.makeText(getContext(), "No permission dialog",
                        Toast.LENGTH_SHORT).show();
            }
        }
        setVisibility(VISIBLE);
        invalidate();
    }

    @Override
    public void close() {
        // keep the music playing in the background like a real phone;
        // only the UI goes away
        try {
            getContext().unregisterReceiver(noisyReceiver);
        } catch (Exception ignored) {
        }
        handler.removeCallbacks(tick);
        setVisibility(GONE);
    }

    @Override
    public void onPermissionsResult(boolean granted) {
        if (granted) {
            loadTracks();
        } else {
            Toast.makeText(getContext(), "Storage access denied",
                    Toast.LENGTH_SHORT).show();
            invalidate();
        }
    }

    @Override
    public void onActivityDestroy() {
        stopPlayback();
    }

    // ---------------------------------------------------------------- library

    private void loadTracks() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Track> list = new ArrayList<>();
                try {
                    Cursor cur = getContext().getContentResolver().query(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            new String[]{
                                    MediaStore.Audio.Media.TITLE,
                                    MediaStore.Audio.Media.ARTIST,
                                    MediaStore.Audio.Media.DURATION,
                                    MediaStore.Audio.Media.DATA},
                            null,
                            null,
                            MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC");
                    if (cur != null) {
                        while (cur.moveToNext()) {
                            Track t = new Track();
                            t.title = cur.getString(0);
                            t.artist = cur.getString(1);
                            t.duration = cur.getLong(2);
                            t.path = cur.getString(3);
                            if (t.title == null || t.title.isEmpty()) {
                                t.title = "Unknown";
                            }
                            if (t.artist == null || t.artist.isEmpty()) {
                                t.artist = "Unknown artist";
                            }
                            list.add(t);
                        }
                        cur.close();
                    }
                } catch (Exception ignored) {
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        tracks = list;
                        sel = Math.max(0, Math.min(sel, Math.max(0, tracks.size() - 1)));
                        showNow = (idx >= 0);
                        scroll = 0;
                        invalidate();
                    }
                });
            }
        }).start();
    }

    // ---------------------------------------------------------------- playback

    private void startTick() {
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 500);
    }

    /** Progress/position refresh while the now-playing screen is visible. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (idx >= 0 && playing) {
                invalidate();
                handler.postDelayed(this, 500);
            }
        }
    };

    private boolean focusAudio() {
        try {
            if (focusRequest == null) {
                focusRequest = new AudioFocusRequest.Builder(
                        AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(
                                        AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build())
                        .setOnAudioFocusChangeListener(focusListener)
                        .build();
            }
            return audio.requestAudioFocus(focusRequest)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Exception e) {
            return true; // no focus support -> play anyway
        }
    }

    private final AudioManager.OnAudioFocusChangeListener focusListener =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int change) {
                    if (change == AudioManager.AUDIOFOCUS_LOSS) {
                        pause();
                        resumeAfterFocus = false;
                    } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        if (playing) {
                            pause();
                            resumeAfterFocus = true;
                        }
                    } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                        if (resumeAfterFocus) {
                            resumeAfterFocus = false;
                            play();
                        }
                    }
                }
            };

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // headphones unplugged: pause, never blast the speaker
            if (playing) {
                pause();
                resumeAfterFocus = false;
            }
        }
    };

    private void ensurePlayer() {
        if (player == null) {
            player = new MediaPlayer();
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    onTrackEnded();
                }
            });
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    prepared = true;
                    mp.start();
                    playing = true;
                    startTick();
                    invalidate();
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    playing = false;
                    Toast.makeText(getContext(), "Can't play this file",
                            Toast.LENGTH_SHORT).show();
                    invalidate();
                    return true;
                }
            });
        }
    }

    private void playTrack(int i) {
        if (tracks.isEmpty() || i < 0 || i >= tracks.size()) return;
        if (!focusAudio()) return;
        ensurePlayer();
        prepared = false;
        idx = i;
        player.reset();
        try {
            player.setDataSource(tracks.get(i).path);
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setVolume(volume, volume);
            player.prepareAsync();
        } catch (Exception e) {
            idx = -1;
            playing = false;
            Toast.makeText(getContext(), "Can't play this file",
                    Toast.LENGTH_SHORT).show();
        }
        if (!showNow) showNow = true;
        sel = i;
        invalidate();
    }

    private void play() {
        if (idx >= 0 && prepared) {
            focusAudio();
            player.start();
            playing = true;
            startTick();
            invalidate();
        }
    }

    private void pause() {
        if (player != null && prepared && playing) {
            player.pause();
            playing = false;
            handler.removeCallbacks(tick);
            invalidate();
        }
    }

    private void togglePlayPause() {
        if (idx < 0) {
            if (!tracks.isEmpty()) {
                playTrack(shuffle ? randomIndex() : sel);
            }
        } else if (playing) {
            pause();
        } else {
            play();
        }
    }

    private void stopPlayback() {
        playing = false;
        idx = -1;
        prepared = false;
        handler.removeCallbacks(tick);
        if (player != null) {
            try {
                player.stop();
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        try {
            if (audio != null && focusRequest != null) {
                audio.abandonAudioFocusRequest(focusRequest);
            }
        } catch (Exception ignored) {
        }
    }

    private void onTrackEnded() {
        playing = false;
        if (repeat == 2) { // repeat one
            playTrack(idx);
            return;
        }
        int next;
        if (shuffle) {
            next = randomIndex();
        } else {
            next = idx + 1;
            if (next >= tracks.size()) {
                if (repeat == 1) next = 0;
                else {
                    idx = -1;
                    prepared = false;
                    handler.removeCallbacks(tick);
                    invalidate();
                    return; // end of library, repeat off -> stop
                }
            }
        }
        playTrack(next);
    }

    private int randomIndex() {
        if (tracks.size() <= 1) return 0;
        int r;
        do {
            r = (int) (Math.random() * tracks.size());
        } while (r == idx);
        return r;
    }

    private void nextTrack() {
        if (tracks.isEmpty()) return;
        playTrack(idx < 0 ? sel : (idx + 1) % tracks.size());
    }

    private void prevTrack() {
        if (tracks.isEmpty()) return;
        playTrack(idx < 0 ? sel : (idx - 1 + tracks.size()) % tracks.size());
    }

    private void seek(int deltaMs) {
        if (player != null && prepared) {
            int pos = player.getCurrentPosition() + deltaMs;
            int dur = Math.max(1, player.getDuration());
            player.seekTo(Math.max(0, Math.min(dur - 500, pos)));
            invalidate();
        }
    }

    private void changeVolume(float delta) {
        volume = Math.max(0f, Math.min(1f, volume + delta));
        if (player != null) player.setVolume(volume, volume);
        Toast.makeText(getContext(),
                "VOL " + Math.round(volume * 10) + "/10", Toast.LENGTH_SHORT).show();
    }

    private void cycleRepeat() {
        repeat = (repeat + 1) % 3;
        String label = (repeat == 0) ? "REPEAT OFF" : (repeat == 1)
                ? "REPEAT ALL" : "REPEAT ONE";
        Toast.makeText(getContext(), label, Toast.LENGTH_SHORT).show();
        invalidate();
    }

    private void toggleShuffle() {
        shuffle = !shuffle;
        Toast.makeText(getContext(), shuffle ? "SHUFFLE ON" : "SHUFFLE OFF",
                Toast.LENGTH_SHORT).show();
        invalidate();
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if (event.getRepeatCount() == 0) {
                    if (showNow) {
                        showNow = false; // back to the list, music keeps playing
                        invalidate();
                    } else if (onClose != null) {
                        onClose.run();
                    }
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (event.getRepeatCount() == 0) cycleRepeat();
                return true;
            case KeyEvent.KEYCODE_STAR:
                if (event.getRepeatCount() == 0) toggleShuffle();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (showNow && event.getRepeatCount() <= 2) changeVolume(0.1f);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (showNow && event.getRepeatCount() <= 2) changeVolume(-0.1f);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (showNow && event.getRepeatCount() <= 2) seek(-5000);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (showNow && event.getRepeatCount() <= 2) seek(5000);
                return true;
        }
        if (!showNow) {
            // list navigation
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (sel > 0) {
                        sel--;
                        if (sel < scroll) scroll = sel;
                        invalidate();
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (sel < tracks.size() - 1) {
                        sel++;
                        if (sel >= scroll + visibleRows()) {
                            scroll = sel - visibleRows() + 1;
                        }
                        invalidate();
                    }
                    return true;
                case KeyEvent.KEYCODE_4:
                    sel = Math.max(0, sel - visibleRows());
                    scroll = Math.max(0, sel - visibleRows() + 1);
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_6:
                    sel = Math.min(tracks.size() - 1, sel + visibleRows());
                    invalidate();
                    return true;
            }
        }
        return false;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (showNow) {
                    togglePlayPause();
                } else if (!tracks.isEmpty()) {
                    playTrack(sel); // list: play focused track
                }
                return true;
            case KeyEvent.KEYCODE_5:
                togglePlayPause();
                return true;
            case KeyEvent.KEYCODE_4:
                if (showNow) {
                    prevTrack();
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_6:
                if (showNow) {
                    nextTrack();
                    return true;
                }
                break;
        }
        return false;
    }

    private int visibleRows() {
        return Math.max(1, (getHeight() - BAR_H - HEADER_H) / ROW_H);
    }

    // ---------------------------------------------------------------- art

    /** Ordered Bayer 4x4 thresholds, scaled to 0..255. */
    private static final int[][] BAYER = {
            {8, 136, 40, 168}, {200, 72, 232, 104},
            {56, 184, 24, 152}, {248, 120, 216, 88}};

    /** Reduces art to white-on-black dithered pixels (the Nothing look). */
    private static Bitmap dither(Bitmap src, int size) {
        Bitmap small = Bitmap.createScaledBitmap(src, size, size, true);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int px = small.getPixel(x, y);
                int a = (px >>> 24) & 0xFF;
                int lum = (int) (0.3 * ((px >> 16) & 0xFF)
                        + 0.59 * ((px >> 8) & 0xFF) + 0.11 * (px & 0xFF));
                boolean white = a > 40 && lum > BAYER[y & 3][x & 3];
                out.setPixel(x, y, white ? 0xFFFFFFFF : 0xFF000000);
            }
        }
        small.recycle();
        return out;
    }

    private void loadArt() {
        final long key = idx;
        final String path = (idx >= 0 && idx < tracks.size())
                ? tracks.get(idx).path : null;
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap result = null;
                try {
                    Bitmap cached = artCache.get(key);
                    if (cached == null && path != null) {
                        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                        mmr.setDataSource(path);
                        byte[] data = mmr.getEmbeddedPicture();
                        mmr.release();
                        if (data != null) {
                            Bitmap full = BitmapFactory.decodeByteArray(data, 0, data.length);
                            if (full != null) {
                                cached = dither(full, ART_SIZE);
                                full.recycle();
                                artCache.put(key, cached);
                            }
                        }
                    }
                    result = cached;
                } catch (Exception ignored) {
                }
                final Bitmap f = result;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        art = f;
                        invalidate();
                    }
                });
            }
        }).start();
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);
        if (!hasPermission()) {
            drawNoAccess(c, W, H);
        } else if (!showNow) {
            drawList(c, W, H);
        } else {
            drawNow(c, W, H);
        }
    }

    private void drawNoAccess(Canvas c, int W, int H) {
        Paint t = Ui.text(14, Ui.FG, Ui.NDOT);
        t.setTextAlign(Paint.Align.CENTER);
        c.drawText("MUSIC PLAYER", W / 2f, 20, t);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);
        Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
        d.setTextAlign(Paint.Align.CENTER);
        c.drawText("NO STORAGE ACCESS", W / 2f, 110, d);
        Paint s = Ui.text(10, Ui.DIM, null);
        s.setTextAlign(Paint.Align.CENTER);
        c.drawText("menu key to grant", W / 2f, 130, s);
        Ui.softkeyBar(c, W, H, "GRANT", "");
    }

    private void drawList(Canvas c, int W, int H) {
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("MUSIC", W / 2f, 20, th);
        Paint cnt = Ui.text(10, Ui.DIM, null);
        cnt.setTextAlign(Paint.Align.RIGHT);
        c.drawText(String.valueOf(tracks.size()), W - 8, 20, cnt);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        if (tracks.isEmpty()) {
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO MUSIC FOUND", W / 2f, 90, d);
        }

        for (int i = scroll; i < tracks.size() && i < scroll + visibleRows(); i++) {
            float y = HEADER_H + (i - scroll) * ROW_H;
            boolean focused = (i == sel);
            boolean current = (i == idx);
            if (focused) {
                c.drawRect(0, y, W, y + ROW_H, Ui.fill(Ui.FG));
            } else {
                Ui.dottedLine(c, 6, y, W - 6, y, 0xFF333333);
            }
            String title = tracks.get(i).title;
            if (current) title = "\u25B6 " + title; // playing marker
            Paint tp = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
            tp.setTextAlign(Paint.Align.LEFT);
            String t = ellipsize(tp, title, W - 56);
            c.drawText(t, 10, y + 18, tp);
            // duration right
            Paint dp = Ui.text(10, focused ? Ui.BG : Ui.DIM, null);
            dp.setTextAlign(Paint.Align.RIGHT);
            c.drawText(mmss(tracks.get(i).duration), W - 8, y + 18, dp);
        }

        Ui.softkeyBar(c, W, getHeight(), tracks.isEmpty() ? "" : "PLAY", "");
    }

    private void drawNow(Canvas c, int W, int H) {
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("MUSIC PLAYER", W / 2f, 20, th);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        // progress line: elapsed left, total right, dotted fill between
        int pos = 0, dur = 0;
        if (player != null && prepared) {
            try {
                pos = player.getCurrentPosition();
                dur = player.getDuration();
            } catch (Exception ignored) {
            }
        }
        if (dur <= 0 && idx >= 0 && idx < tracks.size()) {
            dur = (int) Math.max(1, tracks.get(idx).duration);
        }
        Paint pp = Ui.text(10, Ui.FG, null);
        pp.setTextAlign(Paint.Align.LEFT);
        c.drawText(mmss(pos), 8, 40, pp);
        Paint pd = Ui.text(10, Ui.DIM, null);
        pd.setTextAlign(Paint.Align.RIGHT);
        c.drawText(mmss(dur), W - 8, 40, pd);
        float frac = dur > 0 ? Math.max(0f, Math.min(1f, pos / (float) dur)) : 0f;
        int barY = 44;
        Ui.dottedLine(c, 6, barY, W - 6, barY, 0xFF444444);
        if (frac > 0) {
            c.drawRect(6, barY - 1, 6 + (W - 12) * frac, barY + 1, Ui.fill(Ui.FG));
        }

        // album art: dithered monochrome or a placeholder disc
        int ax = (W - ART_SIZE) / 2;
        int ay = 56;
        Paint frame = Ui.fill(0xFF333333);
        frame.setStyle(Paint.Style.STROKE);
        c.drawRect(ax - 1, ay - 1, ax + ART_SIZE + 1, ay + ART_SIZE + 1, frame);
        if (art != null) {
            c.drawBitmap(art, ax, ay, null);
        } else {
            // spinning-disc placeholder
            Paint dot = Ui.fill(0xFF2A2A2A);
            for (int yy = ay + 5; yy < ay + ART_SIZE; yy += 10) {
                for (int xx = ax + 5; xx < ax + ART_SIZE; xx += 10) {
                    c.drawCircle(xx, yy, 1.2f, dot);
                }
            }
            Paint note = Ui.text(40, Ui.DIM, null);
            note.setTextAlign(Paint.Align.CENTER);
            c.drawText("\u266B", W / 2f, ay + ART_SIZE / 2f + 14, note);
        }

        // title + artist
        Track t = (idx >= 0 && idx < tracks.size()) ? tracks.get(idx) : null;
        Paint tit = Ui.text(13, Ui.FG, Ui.NDOT);
        tit.setTextAlign(Paint.Align.CENTER);
        c.drawText(ellipsize(tit, t != null ? t.title : "NOTHING PLAYING",
                W - 20), W / 2f, ay + ART_SIZE + 22, tit);
        Paint art_ = Ui.text(11, Ui.DIM, null);
        art_.setTextAlign(Paint.Align.CENTER);
        c.drawText(ellipsize(art_, t != null ? t.artist : "", W - 40),
                W / 2f, ay + ART_SIZE + 38, art_);

        // control glyphs:  prev | play/pause | next
        float cy = ay + ART_SIZE + 58;
        Paint g = Ui.fill(playing ? Ui.FG : Ui.RED);
        // prev: two left triangles
        triangle(c, W / 2f - 46, cy, -6, g);
        // play: triangle / pause: two bars
        if (playing) {
            c.drawRect(W / 2f - 5, cy - 7, W / 2f - 1, cy + 7, g);
            c.drawRect(W / 2f + 1, cy - 7, W / 2f + 5, cy + 7, g);
        } else {
            triangle(c, W / 2f - 4, cy, 8, g);
        }
        // next: two right triangles
        triangle(c, W / 2f + 46, cy, 6, g);

        // repeat / shuffle state line
        Paint st = Ui.text(9, Ui.DIM, null);
        st.setTextAlign(Paint.Align.CENTER);
        c.drawText("R:" + (repeat == 0 ? "OFF" : repeat == 1 ? "ALL" : "ONE")
                        + "  S:" + (shuffle ? "ON" : "OFF"),
                W / 2f, cy + 20, st);

        Ui.softkeyBar(c, W, H, "", "RPT");
    }

    /** Simple filled triangle pointing sideways (control glyph). */
    private void triangle(Canvas c, float cx, float cy, float w, Paint p) {
        float h = 6;
        android.graphics.Path path = new android.graphics.Path();
        if (w > 0) {
            path.moveTo(cx, cy - h);
            path.lineTo(cx, cy + h);
            path.lineTo(cx + w, cy);
        } else {
            path.moveTo(cx, cy - h);
            path.lineTo(cx, cy + h);
            path.lineTo(cx + w, cy);
        }
        path.close();
        c.drawPath(path, p);
    }

    private static String mmss(long ms) {
        if (ms < 0) return "0:00";
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private static String ellipsize(Paint p, String s, float maxWidth) {
        if (s == null) return "";
        if (p.measureText(s) <= maxWidth) return s;
        while (s.length() > 1 && p.measureText(s + "\u2026") > maxWidth) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "\u2026";
    }
}
