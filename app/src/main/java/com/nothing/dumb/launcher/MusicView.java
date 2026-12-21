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
    private static final int REQ_PERM = 2100;

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocalMenu menu = new LocalMenu();

    /** "Add source" browser state. */
    private String browsePath = null;          // null = not browsing, "/" = roots
    private final List<BrowseItem> browseList = new ArrayList<>();
    private int browseSel = 0, browseScroll = 0;
    private boolean browseNoAccess = false;

    /** One row in the source browser: a folder or an audio file. */
    private static class BrowseItem {
        java.io.File f;
        String name;   // display name (custom for storage roots)
    }

    /** One track from the MediaStore scan. */
    private static class Track {
        String title, artist, path;
        long duration; // ms, -1 unknown
        long dateAdded;
        long dateModified;
    }

    private static final String[] SORT_LABELS = {
        "TITLE", "ARTIST", "LENGTH", "DATE ADDED", "MODIFIED"
    };

    private List<Track> tracks = new ArrayList<>();
    private int sel = 0, scroll = 0;
    private boolean showNow = false;     // now-playing screen vs list

    // playback
    private MediaPlayer player;
    private int idx = -1;                // index into tracks, -1 = stopped
    private boolean playing = false;
    private boolean resumeAfterFocus = false;
    private int repeat = 0;              // 0 off, 1 all, 2 one
    private boolean shuffle = false;
    private boolean prepared = false;

    // album art (dithered monochrome), loaded per track on a thread
    private Bitmap art;
    private final java.util.Map<Long, Bitmap> artCache = new java.util.HashMap<>();

    // embedded lyrics (ID3v2 USLT), toggled with 7 on the now-playing screen
    private List<String> lyricLines = null;   // wrapped for the screen width
    private String lyricFor = null;           // path lyrics were parsed for
    private boolean lyricShow = false;
    private int lyricScroll = 0;
    private boolean lyricLoading = false;

    // synced (LRC) lyrics: set when the embedded text carries timestamps
    private Lrc lrc = null;
    private List<String> syncWrapped = null;   // wrapped rows of every synced line
    private int[] syncFirstRow = null;         // first wrapped row of each line
    private int[] syncRowCount = null;         // number of wrapped rows of each line
    private int[] syncRowLine = null;          // which line each wrapped row belongs to
    private int lyricBrowse = 0;               // manual scroll offset, in rows
    private long lyricBrowseAt = 0;            // when the user last scrolled by hand

    private AudioManager audio;
    private AudioFocusRequest focusRequest;

    // media session + notification: earbud buttons and notification controls
    private MediaControls controls;

    // ---------------------------------------------------------------- setup

    public MusicView(Context c) {
        this(c, null);
    }

    public MusicView(Context c, AttributeSet a) {
        super(c, a);
        menu.attach(this);
        menu.setCallback(new LocalMenu.Callback() {
            @Override
            public void onSelect(int index, String item) {
                handleMenu(index, item);
            }
        });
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
        // only the UI goes away (the unplug-earbuds listener stays on
        // while a track is loaded, see registerNoisy)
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
        if (controls != null) {
            controls.release();
            controls = null;
        }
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
                                    MediaStore.Audio.Media.DATA,
                                    MediaStore.Audio.Media.DATE_ADDED,
                                    MediaStore.Audio.Media.DATE_MODIFIED},
                            null,
                            null,
                            MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC ");
                    if (cur != null) {
                        while (cur.moveToNext()) {
                            Track t = new Track();
                            t.title = cur.getString(0);
                            t.artist = cur.getString(1);
                            t.duration = cur.getLong(2);
                            t.path = cur.getString(3);
                            t.dateAdded = cur.getLong(4);
                            t.dateModified = cur.getLong(5);
                            if (t.title == null || t.title.isEmpty()) {
                                t.title = "Unknown ";
                            }
                            if (t.artist == null || t.artist.isEmpty()) {
                                t.artist = "Unknown artist ";
                            }
                            list.add(t);
                        }
                        cur.close();
                    }
                } catch (Exception ignored) {
                }
                // re-append user-added sources so "Refresh library"
                // keeps tracks added from the SD card / browser
                try {
                    java.util.Set<String> have = new java.util.HashSet<>();
                    for (Track t : list) have.add(t.path);
                    for (String p : SettingsStore.addedSources(getContext())) {
                        if (!have.contains(p)) {
                            list.add(trackFromFile(new java.io.File(p)));
                        }
                    }
                } catch (Exception ignored) {
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        // Remember the playing/selected tracks in the OLD list
                        // before swapping in the fresh (title-ordered) scan:
                        // sorting the new list may move them to other indices.
                        String keepCurrent = (idx >= 0 && idx < tracks.size())
                                ? tracks.get(idx).path : null;
                        String keepSelected = (sel >= 0 && sel < tracks.size())
                                ? tracks.get(sel).path : null;
                        tracks = list;
                        sortMode = SettingsStore.musicSort(getContext());
                        applySort(sortMode != 0); // db returns title order
                        if (keepCurrent != null) idx = indexOfPath(keepCurrent);
                        if (keepSelected != null) sel = indexOfPath(keepSelected);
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
                handler.postDelayed(this, lyricShow ? 250 : 500);
            }
        }
    };

    private void ensureControls() {
        if (controls != null) return;
        controls = new MediaControls(getContext(), new MediaControls.Callbacks() {
            @Override
            public void onPlay() {
                if (idx < 0) togglePlayPause();
                else if (!playing) play();
            }

            @Override
            public void onPause() {
                pause();
            }

            @Override
            public void onNext() {
                nextTrack();
            }

            @Override
            public void onPrev() {
                prevTrack();
            }

            @Override
            public void onStop() {
                pause();
            }

            @Override
            public void onSeekTo(long ms) {
                if (player != null && prepared) {
                    player.seekTo((int) ms);
                    syncSession();
                }
            }
        });
    }

    /** Tells the media session / notification what is playing right now. */
    private void syncSession() {
        if (idx < 0 || idx >= tracks.size()) {
            if (controls != null) controls.stop();
            return;
        }
        ensureControls();
        Track t = tracks.get(idx);
        long pos = 0;
        long dur = t.duration;
        if (player != null && prepared) {
            try {
                pos = player.getCurrentPosition();
                int d = player.getDuration();
                if (d > 0) dur = d;
            } catch (Exception ignored) {
            }
        }
        controls.update(t.title, t.artist, dur, pos, playing);
    }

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

    private boolean noisyRegistered = false;

    /**
     * Pause when headphones are unplugged. Registered as soon as a player
     * exists and kept until playback stops, so it also works after the music
     * screen was closed and the song plays in the background.
     */
    private void registerNoisy() {
        if (noisyRegistered) return;
        try {
            getContext().registerReceiver(noisyReceiver,
                    new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
            noisyRegistered = true;
        } catch (Exception ignored) {
        }
    }

    private void unregisterNoisy() {
        if (!noisyRegistered) return;
        noisyRegistered = false;
        try {
            getContext().unregisterReceiver(noisyReceiver);
        } catch (Exception ignored) {
        }
    }

    private void ensurePlayer() {
        if (player == null) {
            registerNoisy();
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
                    lyricFor = null;   // lyrics re-parse for the new file
                    lyricLines = null;
                    lrc = null;
                    syncWrapped = null;
                    lyricBrowse = 0;
                    lyricShow = false;
                    lyricLoading = true;
                    loadArt();   // kick off dithered background art
                    invalidate();
                    syncSession();
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    playing = false;
                    Toast.makeText(getContext(), "Can't play this file",
                            Toast.LENGTH_SHORT).show();
                    invalidate();
                    syncSession();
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
            syncSession();
        }
    }

    private void pause() {
        if (player != null && prepared && playing) {
            player.pause();
            playing = false;
            handler.removeCallbacks(tick);
            invalidate();
            syncSession();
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
        unregisterNoisy();
        try {
            if (audio != null && focusRequest != null) {
                audio.abandonAudioFocusRequest(focusRequest);
            }
        } catch (Exception ignored) {
        }
        if (controls != null) controls.stop();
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
                    syncSession();   // idx is -1: removes the notification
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
        if (shuffle) {
            playTrack(randomIndex());
        } else {
            playTrack(idx < 0 ? sel : (idx + 1) % tracks.size());
        }
    }

    private void prevTrack() {
        if (tracks.isEmpty()) return;
        if (shuffle) {
            playTrack(randomIndex());
        } else {
            playTrack(idx < 0 ? sel : (idx - 1 + tracks.size()) % tracks.size());
        }
    }
    private void seek(int deltaMs) {
        if (player != null && prepared) {
            int pos = player.getCurrentPosition() + deltaMs;
            int dur = Math.max(1, player.getDuration());
            player.seekTo(Math.max(0, Math.min(dur - 500, pos)));
            invalidate();
            syncSession();
        }
    }

    /** Up/down keys drive the SYSTEM media volume, not a player-local one. */
    private void changeVolume(float delta) {
        try {
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            int nv = Math.max(0, Math.min(max, cur + (delta > 0 ? 1 : -1)));
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, nv, 0);
            Toast.makeText(getContext(),
                    "VOL " + nv + "/" + max, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(getContext(), "NO VOLUME CONTROL",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void cycleRepeat() {
        repeat = (repeat + 1) % 3;
        String label = (repeat == 0) ? "REPEAT OFF" : (repeat == 1)
                ? "REPEAT ALL" : "REPEAT ONE";
        Toast.makeText(getContext(), label, Toast.LENGTH_SHORT).show();
        invalidate();
    }

    // ---------------------------------------------------------------- sort

    /** 0 = title, 1 = artist, 2 = duration. */
    private int sortMode = 0;

    /**
     * Re-sorts the library (title order from the db, or by the current
     * mode) and remaps the playing track and list selection to their
     * new positions.
     */
    private void applySort(boolean doSort) {
        String curPath = (idx >= 0 && idx < tracks.size())
                ? tracks.get(idx).path : null;
        String selPath = (sel >= 0 && sel < tracks.size())
                ? tracks.get(sel).path : null;
        if (doSort && tracks.size() > 1) {
            java.util.Collections.sort(tracks, new java.util.Comparator<Track>() {
                @Override
                public int compare(Track a, Track b) {
                    if (sortMode == 1) {
                        int c = a.artist.compareToIgnoreCase(b.artist);
                        if (c != 0) return c;
                    } else if (sortMode == 2) {
                        long d = a.duration - b.duration;
                        if (d != 0) return d < 0 ? -1 : 1;
                    } else if (sortMode == 3) {
                        long d = a.dateAdded - b.dateAdded;
                        if (d != 0) return d < 0 ? -1 : 1;
                    } else if (sortMode == 4) {
                        long d = a.dateModified - b.dateModified;
                        if (d != 0) return d < 0 ? -1 : 1;
                    }
                    return a.title.compareToIgnoreCase(b.title);
                }
            });
        }
        if (curPath != null) idx = indexOfPath(curPath);
        if (selPath != null) sel = indexOfPath(selPath);
        scroll = Math.max(0, Math.min(scroll,
                Math.max(0, tracks.size() - visibleRows())));
    }

    private int indexOfPath(String path) {
        for (int i = 0; i < tracks.size(); i++) {
            if (path.equals(tracks.get(i).path)) return i;
        }
        return -1;
    }

    private void cycleSort() {
        sortMode = (sortMode + 1) % SORT_LABELS.length;
        SettingsStore.setMusicSort(getContext(), sortMode);
        applySort(true);
        Toast.makeText(getContext(),
                "SORT: " + SORT_LABELS[sortMode], Toast.LENGTH_SHORT).show();
        invalidate();
    }

    private void toggleShuffle() {
        shuffle = !shuffle;
        Toast.makeText(getContext(), shuffle ? "SHUFFLE ON" : "SHUFFLE OFF",
                Toast.LENGTH_SHORT).show();
        invalidate();
    }

    // ---------------------------------------------------------------- menu

    private void openOptionsMenu() {
        List<String> items = new ArrayList<>();
        items.add("Repeat: " + (repeat == 0 ? "OFF" : repeat == 1 ? "ALL" : "ONE"));
        items.add("Shuffle: " + (shuffle ? "ON" : "OFF"));
        items.add("Sort: " + SORT_LABELS[sortMode]);
        items.add("Refresh library");
        if (hasPermission()) items.add("Add source");
        if (!SettingsStore.addedSources(getContext()).isEmpty()) {
            items.add("Clear added");
        }
        items.add("Exit player");
        menu.open(items);
        invalidate();
    }
    private void handleMenu(int index, String item) {
        if (item.startsWith("Repeat:")) {
            cycleRepeat();
        } else if (item.startsWith("Shuffle:")) {
            toggleShuffle();
        } else if (item.startsWith("Sort:")) {
            cycleSort();
        } else if (item.equals("Refresh library")) {
            loadTracks();
            Toast.makeText(getContext(), "Scanning...", Toast.LENGTH_SHORT).show();
        } else if (item.equals("Add source")) {
            startBrowse();
        } else if (item.equals("Clear added")) {
            clearAdded();
        } else if (item.equals("Exit player")) {
            if (onClose != null) onClose.run();
        }
    }

    // ------------------------------------------------------- source browser

    /** Forgets every user-added source and drops them from the live list. */
    private void clearAdded() {
        try {
            java.util.List<String> saved =
                    SettingsStore.addedSources(getContext());
            SettingsStore.setAddedSources(getContext(),
                    new ArrayList<String>());
            String curPath = (idx >= 0 && idx < tracks.size())
                    ? tracks.get(idx).path : null;
            java.util.Iterator<Track> it = tracks.iterator();
            while (it.hasNext()) {
                if (saved.contains(it.next().path)) it.remove();
            }
            if (curPath != null && saved.contains(curPath)) {
                stopPlayback();
                idx = -1;
                showNow = false;
            }
            sel = Math.max(0, Math.min(sel, Math.max(0, tracks.size() - 1)));
            scroll = Math.max(0, Math.min(scroll,
                    Math.max(0, tracks.size() - visibleRows())));
            Toast.makeText(getContext(), "ADDED SOURCES CLEARED",
                    Toast.LENGTH_SHORT).show();
            invalidate();
        } catch (Exception ignored) {
        }
    }

    private void startBrowse() {
        browsePath = "/";
        loadBrowseDir();
    }

    /**
     * Lists folders + audio files of browsePath onto browseList.
     * Path "/" is the storage root: internal storage + every mounted
     * SD card below /storage.
     */
    private void loadBrowseDir() {
        browseList.clear();
        browseSel = 0;
        browseScroll = 0;
        browseNoAccess = false;

        if ("/".equals(browsePath)) {
            addRoot(new java.io.File("/sdcard"), "Internal storage");
            java.io.File st = new java.io.File("/storage");
            java.io.File[] mounts = st.listFiles();
            if (mounts != null) {
                java.util.Arrays.sort(mounts);
                for (java.io.File m : mounts) {
                    if (!m.isDirectory() || m.isHidden()) continue;
                    String n = m.getName().toLowerCase(Locale.US);
                    if (n.equals("emulated") || n.equals("self")) continue;
                    addRoot(m, "SD card " + m.getName());
                }
            }
            invalidate();
            return;
        }

        java.io.File dir = new java.io.File(browsePath);
        java.io.File[] files = dir.listFiles();
        if (files == null) {
            browseNoAccess = true;   // unreadable directory
            invalidate();
            return;
        }
        java.util.Arrays.sort(files);
        for (java.io.File f : files) {
            if (f.isHidden()) continue;
            if (f.isDirectory()) {
                BrowseItem it = new BrowseItem();
                it.f = f;
                it.name = f.getName();
                browseList.add(it);
            }
        }
        for (java.io.File f : files) {
            if (f.isHidden()) continue;
            String n = f.getName().toLowerCase(Locale.US);
            if (f.isFile() && (n.endsWith(".mp3") || n.endsWith(".ogg")
                    || n.endsWith(".wav") || n.endsWith(".m4a")
                    || n.endsWith(".flac") || n.endsWith(".3gpp")
                    || n.endsWith(".aac") || n.endsWith(".mid"))) {
                BrowseItem it = new BrowseItem();
                it.f = f;
                it.name = f.getName();
                browseList.add(it);
            }
        }
        invalidate();
    }

    private void addRoot(java.io.File f, String label) {
        BrowseItem it = new BrowseItem();
        it.f = f;
        it.name = label;
        browseList.add(it);
    }

    /** Parent is a storage root -> back goes to the browser root instead. */
    private boolean atStorageRoot() {
        java.io.File parent = new java.io.File(browsePath).getParentFile();
        if (parent == null) return true;
        String pp = parent.getAbsolutePath();
        return pp.equals("/") || pp.equals("/storage");
    }

    /** Keys while the source browser is open. */
    private boolean browseKey(int keyCode, KeyEvent event) {
        if (event.getRepeatCount() > 0) return true;
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if ("/".equals(browsePath) || atStorageRoot()) {
                    browsePath = null; // leave the browser
                } else {
                    // one level up
                    String p = browsePath.endsWith("/")
                            ? browsePath : browsePath + "/";
                    int cut = p.lastIndexOf('/', p.length() - 2);
                    browsePath = (cut <= 0) ? "/" : p.substring(0, cut);
                    loadBrowseDir();
                }
                invalidate();
                return true;
            case KeyEvent.KEYCODE_MENU:
                // left softkey = ADD: adds the focused file, or every
                // audio file under the focused folder (recursive)
                if (browseSel < browseList.size()) {
                    java.io.File f = browseList.get(browseSel).f;
                    if (f.isDirectory()) {
                        addFolder(f);
                    } else {
                        addSource(f, true);
                    }
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (browseSel > 0) {
                    browseSel--;
                    if (browseSel < browseScroll) browseScroll = browseSel;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (browseSel < browseList.size() - 1) {
                    browseSel++;
                    int vis = visibleRows();
                    if (browseSel >= browseScroll + vis) {
                        browseScroll = browseSel - vis + 1;
                    }
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (browseSel < browseList.size()) {
                    java.io.File f = browseList.get(browseSel).f;
                    if (f.isDirectory()) {
                        browsePath = f.getAbsolutePath();
                        loadBrowseDir();
                    } else {
                        addSource(f, true);
                    }
                }
                return true;
        }
        return true;
    }

    /** Track built from a plain file (title = file name, no metadata). */
    private static Track trackFromFile(java.io.File f) {
        Track t = new Track();
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        t.title = (dot > 0) ? name.substring(0, dot) : name;
        t.artist = "Added";
        t.duration = -1;
        t.path = f.getAbsolutePath();
        return t;
    }

    /** True if the file name has a supported audio extension. */
    private static boolean isAudioName(String lowerName) {
        return lowerName.endsWith(".mp3") || lowerName.endsWith(".ogg")
                || lowerName.endsWith(".wav") || lowerName.endsWith(".m4a")
                || lowerName.endsWith(".flac") || lowerName.endsWith(".3gpp")
                || lowerName.endsWith(".aac") || lowerName.endsWith(".mid");
    }

    /** True if the file was appended (false = already in the library). */
    private boolean addSource(java.io.File f, boolean toast) {
        if (indexOfPath(f.getAbsolutePath()) >= 0) {
            if (toast) Toast.makeText(getContext(), "ALREADY IN LIST",
                    Toast.LENGTH_SHORT).show();
            return false;
        }
        tracks.add(trackFromFile(f));
        persistAddedSource(f.getAbsolutePath());
        if (toast) Toast.makeText(getContext(),
                "ADDED: " + f.getName(), Toast.LENGTH_SHORT).show();
        invalidate();
        return true;
    }

    /** Remembers an added path across library refreshes. */
    private void persistAddedSource(String path) {
        try {
            java.util.List<String> l = SettingsStore.addedSources(getContext());
            if (!l.contains(path)) {
                l.add(path);
                SettingsStore.setAddedSources(getContext(), l);
            }
        } catch (Exception ignored) {
        }
    }

    /** Adds every audio file under a folder, recursively (subfolders too). */
    private void addFolder(java.io.File dir) {
        java.util.List<java.io.File> found = new ArrayList<>();
        collectAudio(dir, found);
        int n = 0;
        for (java.io.File f : found) {
            if (addSource(f, false)) n++;
        }
        Toast.makeText(getContext(),
                found.isEmpty() ? "NO SONGS IN FOLDER"
                        : "ADDED " + n + " TRACKS",
                Toast.LENGTH_SHORT).show();
        invalidate();
    }

    private void collectAudio(java.io.File dir,
            java.util.List<java.io.File> out) {
        java.io.File[] files = dir.listFiles();
        if (files == null) return;      // unreadable -> skip silently
        for (java.io.File f : files) {
            if (f.isHidden()) continue;
            if (f.isDirectory()) {
                collectAudio(f, out);
            } else if (isAudioName(f.getName().toLowerCase(Locale.US))) {
                out.add(f);
            }
        }
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        // options menu takes over every key while open
        if (menu.isOpen()) return menu.onKey(keyCode);
        // source browser takes over while open
        if (browsePath != null) return browseKey(keyCode, event);

        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if (event.getRepeatCount() == 0) {
                    if (lyricShow) {
                        lyricShow = false; // close lyrics only
                        invalidate();
                    } else if (showNow) {
                        showNow = false; // back to the list, music keeps playing
                        invalidate();
                    } else if (onClose != null) {
                        onClose.run();
                    }
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (event.getRepeatCount() == 0) openOptionsMenu();
                return true;
            case KeyEvent.KEYCODE_STAR:
                if (event.getRepeatCount() == 0) toggleShuffle();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (showNow) {
                    if (lyricShow) {
                        scrollLyrics(-1);
                        return true;
                    }
                    if (event.getRepeatCount() <= 2) changeVolume(0.1f);
                    return true;
                }
                break;   // list mode: fall through to list navigation
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (showNow) {
                    if (lyricShow) {
                        scrollLyrics(1);
                        return true;
                    }
                    if (event.getRepeatCount() <= 2) changeVolume(-0.1f);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (showNow) {
                    if (event.getRepeatCount() <= 2) seek(-5000);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (showNow) {
                    if (event.getRepeatCount() <= 2) seek(5000);
                    return true;
                }
                break;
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
        if (menu.isOpen()) return menu.onKeyUp(keyCode);
        if (browsePath != null) return true; // browser eats key-ups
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
            case KeyEvent.KEYCODE_7:
                if (showNow) {
                    toggleLyrics();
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

    /**
     * Some firmwares' MediaMetadataRetriever never extracts embedded
     * pictures, so we scan the ID3v2 tag ourselves for an APIC frame
     * (v2.3 and v2.4 both: the frame size encoding differs).
     */
    private static byte[] id3Apic(String path) {
        try {
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(path, "r");
            byte[] head = new byte[10];
            raf.readFully(head);
            if (head[0] != 'I' || head[1] != 'D' || head[2] != '3') {
                raf.close();
                return null;
            }
            int ver = head[3] & 0xFF;
            int tagSize = ((head[6] & 0x7F) << 21) | ((head[7] & 0x7F) << 14)
                    | ((head[8] & 0x7F) << 7) | (head[9] & 0x7F);
            int toRead = Math.min(tagSize, 2 * 1024 * 1024);
            byte[] tag = new byte[toRead];
            raf.readFully(tag);
            raf.close();
            int pos = 0;
            while (pos + 10 <= toRead) {
                if (tag[pos] == 0) break;   // padding
                String id = new String(tag, pos, 4, "ISO-8859-1");
                int fs = ((tag[pos + 4] & 0xFF) << 24) | ((tag[pos + 5] & 0xFF) << 16)
                        | ((tag[pos + 6] & 0xFF) << 8) | (tag[pos + 7] & 0xFF);
                if (ver >= 4) { // v2.4 uses syncsafe frame sizes
                    fs = ((fs & 0x7F000000) >>> 3) | ((fs & 0x007F0000) >>> 2)
                            | ((fs & 0x00007F00) >>> 1) | (fs & 0x0000007F);
                }
                if (fs <= 0 || pos + 10 + fs > toRead) break;
                if (id.equals("APIC")) {
                    int end = pos + 10 + fs;
                    int e = pos + 10;
                    int enc = tag[e] & 0xFF;
                    e++;                      // encoding byte
                    while (e < end && tag[e] != 0) e++;   // mime
                    e++;                      // mime terminator
                    e++;                      // picture type
                    if (enc == 0) {           // latin-1 description
                        while (e < end && tag[e] != 0) e++;
                        e++;
                    } else {                  // utf-16 description
                        while (e + 1 < end && !(tag[e] == 0 && tag[e + 1] == 0)) e++;
                        e += 2;
                    }
                    if (e < end) {
                        byte[] img = java.util.Arrays.copyOfRange(tag, e, end);
                        if (img.length > 4) return img;
                    }
                }
                pos += 10 + fs;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * Extracts embedded lyrics: the ID3v2 USLT frame ("unsynced lyrics",
     * v2.3 and v2.4). Returns the raw text, or null when the file has
     * none. Structure: [encoding][language 3b][descriptor 0-terminated]
     * [lyrics text to end of frame].
     */
    private static String id3Uslt(String path) {
        try {
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(path, "r");
            byte[] head = new byte[10];
            raf.readFully(head);
            if (head[0] != 'I' || head[1] != 'D' || head[2] != '3') {
                raf.close();
                return null;
            }
            int ver = head[3] & 0xFF;
            int tagSize = ((head[6] & 0x7F) << 21) | ((head[7] & 0x7F) << 14)
                    | ((head[8] & 0x7F) << 7) | (head[9] & 0x7F);
            int toRead = Math.min(tagSize, 2 * 1024 * 1024);
            byte[] tag = new byte[toRead];
            raf.readFully(tag);
            raf.close();
            int pos = 0;
            while (pos + 10 <= toRead) {
                if (tag[pos] == 0) break;   // padding
                String id = new String(tag, pos, 4, "ISO-8859-1");
                int fs = ((tag[pos + 4] & 0xFF) << 24) | ((tag[pos + 5] & 0xFF) << 16)
                        | ((tag[pos + 6] & 0xFF) << 8) | (tag[pos + 7] & 0xFF);
                if (ver >= 4) { // v2.4 uses syncsafe frame sizes
                    fs = ((fs & 0x7F000000) >>> 3) | ((fs & 0x007F0000) >>> 2)
                            | ((fs & 0x00007F00) >>> 1) | (fs & 0x0000007F);
                }
                if (fs <= 0 || pos + 10 + fs > toRead) break;
                if (id.equals("USLT")) {
                    int end = pos + 10 + fs;
                    int e = pos + 10;
                    int enc = tag[e] & 0xFF;
                    e++;                       // encoding byte
                    e += 3;                    // language
                    // content descriptor, 0-terminated per encoding
                    if (enc == 1 || enc == 2) {
                        while (e + 1 < end
                                && !(tag[e] == 0 && tag[e + 1] == 0)) {
                            e += 2;
                        }
                        e += 2;
                    } else {
                        while (e < end && tag[e] != 0) e++;
                        e++;
                    }
                    if (e < end) {
                        byte[] txt = java.util.Arrays.copyOfRange(
                                tag, e, end);
                        String cs = (enc == 1) ? "UTF-16"
                                : (enc == 2) ? "UTF-16BE"
                                : (enc == 3) ? "UTF-8" : "ISO-8859-1";
                        String s = new String(txt, cs).replace("\r", "");
                        if (!s.trim().isEmpty()) return s;
                    }
                }
                pos += 10 + fs;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Ordered Bayer 4x4 thresholds, scaled to 0..255. */
    private static final int[][] BAYER = {
            {8, 136, 40, 168}, {200, 72, 232, 104},
            {56, 184, 24, 152}, {248, 120, 216, 88}};

    /**
     * Reduces art to white-on-black dithered pixels covering the whole
     * screen (center-crop scaled), the Nokia player look.
     */
    private static Bitmap ditherBg(Bitmap src, int w, int h) {
        float scale = Math.max(w / (float) src.getWidth(),
                h / (float) src.getHeight());
        int sw = Math.round(src.getWidth() * scale);
        int sh = Math.round(src.getHeight() * scale);
        Bitmap cover = Bitmap.createScaledBitmap(src, sw, sh, true);
        int offX = Math.max(0, (sw - w) / 2);
        int offY = Math.max(0, (sh - h) / 2);
        Bitmap crop = Bitmap.createBitmap(cover, offX, offY,
                Math.min(w, cover.getWidth()), Math.min(h, cover.getHeight()));
        int cw = crop.getWidth(), ch = crop.getHeight();
        int[] in = new int[cw * ch];
        crop.getPixels(in, 0, cw, 0, 0, cw, ch);
        crop.recycle();
        if (cover != src && cover != crop) cover.recycle();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int[] outPx = new int[w * h];
        for (int y = 0; y < h; y++) {
            int sy = Math.min(y, ch - 1);
            int bay = BAYER[sy & 3][0];
            for (int x = 0; x < w; x++) {
                int sx = Math.min(x, cw - 1);
                int px = in[sy * cw + sx];
                int a = (px >>> 24) & 0xFF;
                int lum = (int) (0.3 * ((px >> 16) & 0xFF)
                        + 0.59 * ((px >> 8) & 0xFF) + 0.11 * (px & 0xFF));
                boolean white = a > 40 && lum > BAYER[sy & 3][x & 3];
                outPx[y * w + x] = white ? 0xFFFFFFFF : 0xFF000000;
            }
        }
        out.setPixels(outPx, 0, w, 0, 0, w, h);
        return out;
    }

    private void loadArt() {
        final long key = idx;
        final int w = getWidth();
        final int h = getHeight();
        final String path = (idx >= 0 && idx < tracks.size())
                ? tracks.get(idx).path : null;
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap result = null;
                try {
                    Bitmap cached = artCache.get(key);
                    if (cached == null && path != null && w > 0 && h > 0) {
                        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                        mmr.setDataSource(path);
                        byte[] data = mmr.getEmbeddedPicture();
                        mmr.release();
                        if (data == null) data = id3Apic(path); // fw fallback
                        android.util.Log.i("MusicView",
                                "loadArt: embedded=" + (data != null));
                        if (data != null) {
                            Bitmap full = BitmapFactory.decodeByteArray(data, 0, data.length);
                            if (full != null) {
                                cached = ditherBg(full, w, h);
                                full.recycle();
                                artCache.put(key, cached);
                            }
                        }
                    }
                    result = cached;
                } catch (Exception ignored) {
                }
                final Bitmap f = result;
                // embedded lyrics: parse once per file on this same
                // background thread
                List<String> newLyrics = null;
                Lrc newLrc = null;
                if (path != null && !path.equals(lyricFor)) {
                    String raw = id3Uslt(path);
                    if (raw != null) {
                        List<String> lines = new ArrayList<>(
                                java.util.Arrays.asList(raw.split("\\r\\n|\\r|\\n")));
                        Lrc parsed = Lrc.parse(lines);
                        if (parsed.isSynced()) {
                            // timestamped (LRC) lyrics: follow the playback position
                            newLrc = parsed;
                            newLyrics = new ArrayList<>(
                                    java.util.Arrays.asList(parsed.texts));
                        } else {
                            // plain lyrics: header tags removed, scrolled by hand
                            newLyrics = Lrc.plainLines(lines);
                        }
                    }
                }
                final List<String> fLyrics = newLyrics;
                final Lrc fLrc = newLrc;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        art = f;
                        if (path != null && !path.equals(lyricFor)) {
                            lyricFor = path;
                            lyricLines = fLyrics;   // null = file has none
                            lrc = fLrc;
                            syncWrapped = null;
                            lyricBrowse = 0;
                            lyricScroll = 0;
                            lyricShow = lyricShow && fLyrics != null;
                            lyricLoading = false;
                            lyricWrapped = null;
                        }
                        invalidate();
                    }
                });
            }
        }).start();
    }

    // ---------------------------------------------------------------- lyrics

    private void toggleLyrics() {
        lyricShow = !lyricShow;
        lyricScroll = 0;
        if (lyricShow && lyricLines != null && lyricLines.isEmpty()) {
            Toast.makeText(getContext(), "NO LYRICS", Toast.LENGTH_SHORT).show();
            lyricShow = false;
        }
        invalidate();
    }

    private void scrollLyrics(int dir) {
        if (lrc != null && lrc.isSynced()) {
            // synced lyrics follow the song; UP/DOWN browse for 3 seconds
            lyricBrowse += dir;
            lyricBrowseAt = System.currentTimeMillis();
            invalidate();
            return;
        }
        if (lyricWrapped == null) return;
        lyricScroll = Math.max(0, Math.min(lyricWrapped.size() - 1,
                lyricScroll + dir));
        invalidate();
    }

    // cached wrapped lines for the current lyric text + screen width
    private List<String> lyricWrapped = null;

    /** Wraps lyric text to the screen; null when there is nothing to show. */
    private List<String> wrapLyrics() {
        if (lyricLines == null || lyricLines.isEmpty()) return null;
        Paint p = Ui.text(12, Ui.FG, null);
        int maxW = getWidth() - 24;
        List<String> out = new ArrayList<>();
        for (String raw : lyricLines) {
            if (raw.isEmpty()) {
                out.add("");
                continue;
            }
            String line = raw;
            while (p.measureText(line) > maxW) {
                int cut = line.length();
                while (cut > 1 && p.measureText(line.substring(0, cut)) > maxW) {
                    cut--;
                }
                int space = line.lastIndexOf(' ', cut);
                if (space > 0) cut = space;
                out.add(line.substring(0, cut));
                line = line.substring(cut).trim();
            }
            out.add(line);
        }
        return out;
    }

    /** Wraps every synced line to the screen and remembers where each one starts. */
    private void wrapSynced() {
        Paint p = Ui.text(12, Ui.FG, null);
        int maxW = getWidth() - 36;   // room for the red marker on the left
        int n = lrc.texts.length;
        syncWrapped = new ArrayList<>();
        syncFirstRow = new int[n];
        syncRowCount = new int[n];
        List<Integer> rowLine = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            syncFirstRow[i] = syncWrapped.size();
            String line = lrc.texts[i];
            int rows = 0;
            while (!line.isEmpty() && p.measureText(line) > maxW) {
                int cut = line.length();
                while (cut > 1 && p.measureText(line.substring(0, cut)) > maxW) {
                    cut--;
                }
                int space = line.lastIndexOf(' ', cut);
                if (space > 0) cut = space;
                syncWrapped.add(line.substring(0, cut));
                rowLine.add(i);
                line = line.substring(cut).trim();
                rows++;
            }
            syncWrapped.add(line);   // may be "" for an instrumental gap
            rowLine.add(i);
            syncRowCount[i] = rows + 1;
        }
        syncRowLine = new int[rowLine.size()];
        for (int i = 0; i < syncRowLine.length; i++) syncRowLine[i] = rowLine.get(i);
    }

    /**
     * Synced lyrics: the line being sung is bright with a red marker and
     * kept near the middle of the panel; other lines are dim. UP/DOWN
     * browse by hand and the view snaps back after 3 seconds.
     */
    private void drawSyncedLyrics(Canvas c, int W, int H) {
        if (syncWrapped == null) wrapSynced();
        if (lyricBrowse != 0
                && System.currentTimeMillis() - lyricBrowseAt > 3000) {
            lyricBrowse = 0;
        }
        int pos = 0;
        if (player != null && prepared) {
            try {
                pos = player.getCurrentPosition();
            } catch (Exception ignored) {
            }
        }
        int cur = lrc.indexAt(pos);
        int lineH = 15;
        int top = 40;
        int vis = Math.max(1, (H - BAR_H - top - 26) / lineH);
        int rows = syncWrapped.size();

        int curFirst = (cur < 0) ? 0 : syncFirstRow[cur];
        int curCount = (cur < 0) ? 0 : syncRowCount[cur];
        int base = curFirst - Math.max(0, (vis - curCount) / 2);
        int maxTop = Math.max(0, rows - vis);
        // clamp the manual offset so extra presses at the ends do nothing
        lyricBrowse = Math.max(-base, Math.min(maxTop - base, lyricBrowse));
        int topRow = Math.max(0, Math.min(maxTop, base + lyricBrowse));

        Paint active = Ui.text(12, Ui.FG, null);
        active.setTextAlign(Paint.Align.LEFT);
        Paint dim = Ui.text(12, Ui.DIM, null);
        dim.setTextAlign(Paint.Align.LEFT);
        Paint dot = Ui.fill(Ui.RED);

        for (int i = 0; i < vis && topRow + i < rows; i++) {
            int r = topRow + i;
            int line = syncRowLine[r];
            boolean isActive = (line == cur);
            float y = top + (i + 1) * lineH;
            String text = syncWrapped.get(r);
            if (isActive && text.isEmpty()) text = "...";
            c.drawText(text, 20, y, isActive ? active : dim);
            if (isActive && r == syncFirstRow[line]) {
                c.drawCircle(10, y - 4, 2.5f, dot);
            }
        }

        Paint hint = Ui.text(9, Ui.DIM, null);
        hint.setTextAlign(Paint.Align.CENTER);
        c.drawText("up/down = browse, 7 = close", W / 2f, H - BAR_H - 8, hint);
    }

    /** Full-screen lyrics panel over the now-playing art. */
    private void drawLyrics(Canvas c, int W, int H) {
        // translucent panel so the art stays faintly visible
        Paint panel = Ui.fill(0xE6000000);
        c.drawRect(0, 30, W, H - BAR_H, panel);
        Paint th = Ui.text(14, Ui.RED, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("LYRICS", W / 2f, 20, th);

        if (lyricLines == null) {
            Paint d = Ui.text(11, Ui.DIM, null);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText(lyricLoading ? "LOADING..." : "NO LYRICS",
                    W / 2f, H / 2f, d);
            return;
        }
        if (lrc != null && lrc.isSynced()) {
            drawSyncedLyrics(c, W, H);
            return;
        }
        if (lyricWrapped == null) lyricWrapped = wrapLyrics();
        if (lyricWrapped.isEmpty()) {
            Paint d = Ui.text(11, Ui.DIM, null);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO LYRICS", W / 2f, H / 2f, d);
            return;
        }
        int lineH = 15;
        int top = 40;
        int vis = (H - BAR_H - top - 26) / lineH;
        if (lyricScroll > lyricWrapped.size() - vis) {
            lyricScroll = Math.max(0, lyricWrapped.size() - vis);
        }
        Paint tp = Ui.text(12, Ui.FG, null);
        tp.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < vis && lyricScroll + i < lyricWrapped.size(); i++) {
            c.drawText(lyricWrapped.get(lyricScroll + i),
                    12, top + (i + 1) * lineH, tp);
        }
        // scroll indicator
        if (lyricWrapped.size() > vis) {
            Paint sc = Ui.text(9, Ui.DIM, null);
            sc.setTextAlign(Paint.Align.RIGHT);
            c.drawText((lyricScroll + vis) + "/" + lyricWrapped.size(),
                    W - 8, H - BAR_H - 8, sc);
        }
        Paint hint = Ui.text(9, Ui.DIM, null);
        hint.setTextAlign(Paint.Align.CENTER);
        c.drawText("up/down = scroll, 7 = close", W / 2f, H - BAR_H - 8, hint);
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);
        if (!hasPermission()) {
            drawNoAccess(c, W, H);
        } else if (browsePath != null) {
            drawBrowse(c, W, H);
        } else if (!showNow) {
            drawList(c, W, H);
        } else {
            drawNow(c, W, H);
            if (lyricShow) drawLyrics(c, W, H);
        }
        menu.draw(c, W, H);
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
        // album art as full-screen dithered background (Nokia player look);
        // dimmed so the overlays stay readable
        if (art != null) {
            c.drawBitmap(art, 0, 0, null);
            c.drawColor(0x99000000);
        } else {
            // placeholder: faint dot field with a note glyph
            Paint dot = Ui.fill(0xFF222222);
            for (int yy = 34; yy < H - 30; yy += 12) {
                for (int xx = 8; xx < W; xx += 12) {
                    c.drawCircle(xx, yy, 1.1f, dot);
                }
            }
            Paint note = Ui.text(44, 0xFF3A3A3A, null);
            note.setTextAlign(Paint.Align.CENTER);
            c.drawText("\u266B", W / 2f, H / 2f + 10, note);
            c.drawColor(0x88000000);
        }

        // header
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

        // title + artist, pinned above the control row
        Track t = (idx >= 0 && idx < tracks.size()) ? tracks.get(idx) : null;
        Paint tit = Ui.text(13, Ui.FG, Ui.NDOT);
        tit.setTextAlign(Paint.Align.CENTER);
        c.drawText(ellipsize(tit, t != null ? t.title : "NOTHING PLAYING",
                W - 20), W / 2f, H - 92, tit);
        Paint art_ = Ui.text(11, Ui.DIM, null);
        art_.setTextAlign(Paint.Align.CENTER);
        c.drawText(ellipsize(art_, t != null ? t.artist : "", W - 40),
                W / 2f, H - 76, art_);

        // control glyphs:  prev | play/pause | next
        float cy = H - 54;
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

        Ui.softkeyBar(c, W, H, "", "");
    }

    /** Source browser: folders + audio files, ADD on the focused file. */
    private void drawBrowse(Canvas c, int W, int H) {
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("ADD SOURCE", W / 2f, 20, th);
        Paint pt = Ui.text(9, Ui.DIM, null);
        pt.setTextAlign(Paint.Align.CENTER);
        String p = "/".equals(browsePath) ? "choose storage" : browsePath;
        if (p.startsWith("/sdcard")) p = p.substring(7);
        c.drawText(p.length() > 32 ? "\u2026" + p.substring(p.length() - 31) : p,
                W / 2f, 34, pt);
        Ui.dottedLine(c, 6, 40, W - 6, 40, Ui.DIM);

        if (browseNoAccess) {
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO ACCESS", W / 2f, 100, d);
        } else if (browseList.isEmpty()) {
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText("EMPTY FOLDER", W / 2f, 100, d);
        }
        int first = Math.max(0, Math.min(browseScroll, browseList.size() - 1));
        for (int i = first; i < browseList.size()
                && i < first + visibleRows(); i++) {
            float y = HEADER_H + 20 + (i - first) * ROW_H;
            boolean focused = (i == browseSel);
            BrowseItem bi = browseList.get(i);
            boolean isDir = bi.f.isDirectory();
            if (focused) {
                c.drawRect(0, y, W, y + ROW_H, Ui.fill(Ui.FG));
            } else {
                Ui.dottedLine(c, 6, y, W - 6, y, 0xFF333333);
            }
            String name = bi.name;
            if (isDir) name = "\u25A6 " + name;   // folder squares glyph
            Paint tp = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
            tp.setTextAlign(Paint.Align.LEFT);
            String s = ellipsize(tp, name, W - 56);
            c.drawText(s, 10, y + 18, tp);
            Paint ap = Ui.text(9, focused ? Ui.BG : Ui.DIM, null);
            ap.setTextAlign(Paint.Align.RIGHT);
            c.drawText(isDir ? "OPEN" : "ADD", W - 8, y + 18, ap);
        }
        Ui.softkeyBar(c, W, getHeight(), "ADD", "");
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
