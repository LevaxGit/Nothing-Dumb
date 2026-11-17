package com.nothing.dumb.launcher;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Built-in video browser: lists camera videos, center opens the focused
 * one in the firmware's own video player app (we never decode video
 * ourselves). Back exits.
 */
public class VideoListView extends View implements LocalApps.Local,
        LocalApps.LocalExtras {

    private static final int LIST_ROWS = 7, ROW_H = 30, HEADER_H = 34;
    private static final int REQ_PERM = 2400;

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private static class Vid {
        long id;
        String name;
        long duration;
    }

    private List<Vid> vids = new ArrayList<>();
    private int sel = 0, scroll = 0;
    private boolean loaded = false;
    private boolean requested = false;

    public VideoListView(Context c) {
        this(c, null);
    }

    public VideoListView(Context c, AttributeSet a) {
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
                                    MediaStore.Video.Media._ID,
                                    MediaStore.Video.Media.DISPLAY_NAME,
                                    MediaStore.Video.Media.DURATION},
                            null, null,
                            MediaStore.Video.Media.DATE_ADDED + " DESC");
                    if (cur != null) {
                        while (cur.moveToNext()) {
                            Vid v = new Vid();
                            v.id = cur.getLong(0);
                            v.name = cur.getString(1);
                            v.duration = cur.getLong(2);
                            if (v.name != null) list.add(v);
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

    /** Opens the focused video in the system video player app. */
    private void playExternal(Vid v) {
        try {
            Uri uri = ContentUris.withAppendedId(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v.id);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "video/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getContext().startActivity(i);
        } catch (Exception e) {
            Toast.makeText(getContext(), "NO VIDEO PLAYER",
                    Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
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
                    playExternal(vids.get(sel));
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_MENU:
                if (onClose != null) onClose.run();
                return true;
        }
        return true;
    }

    // ---------------------------------------------------------------- draw

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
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
