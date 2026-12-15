package com.nothing.dumb.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.AttributeSet;
import android.util.LruCache;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

public class PhotosView extends View implements LocalApps.Local, LocalApps.LocalExtras {

    private static final int COLS = 3, ROWS = 4;
    private static final int CELL_W = 80, CELL_H = 62;
    private static final int GRID_TOP = 46;
    private static final int THUMB = 76;
    private static final int REQ_PERM = 2300;

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private List<String> paths = new ArrayList<>();
    private int page = 0, row = 0, col = 0;

    private boolean full = false;
    private int fullIdx = 0;
    private Bitmap fullBmp;
    private boolean loading = false;
    
    // Zoom state
    private float zoomLevel = 1.0f; // 1.0 = fit, >1.0 = zoomed
    private int panX = 0, panY = 0;

    private boolean loaded = false;
    private boolean requested = false;

    private final LruCache<String, Bitmap> thumbs =
            new LruCache<String, Bitmap>(24) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return 1;
                }
            };

    public PhotosView(Context c) { this(c, null); }
    public PhotosView(Context c, AttributeSet a) { super(c, a); }

    @Override
    public void setOnClose(Runnable r) { onClose = r; }

    private boolean hasPermission() {
        return getContext().checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void open() {
        setVisibility(VISIBLE);
        if (hasPermission()) {
            if (!loaded) loadPhotos();
        } else if (!requested) {
            requested = true;
            try {
                ((Activity) getContext()).requestPermissions(new String[]{
                        android.Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
            } catch (Exception e) {
                Toast.makeText(getContext(), "No permission dialog", Toast.LENGTH_SHORT).show();
            }
        }
        invalidate();
    }

    @Override
    public void close() {
        full = false;
        fullBmp = null;
        zoomLevel = 1.0f;
        setVisibility(GONE);
    }

    @Override
    public void onPermissionsResult(boolean granted) {
        if (granted) loadPhotos();
        else {
            Toast.makeText(getContext(), "Photos access denied", Toast.LENGTH_SHORT).show();
            invalidate();
        }
    }

    @Override
    public void onActivityDestroy() {
        thumbs.evictAll();
        fullBmp = null;
    }

    private void loadPhotos() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<String> list = new ArrayList<>();
                try {
                    Cursor cur = getContext().getContentResolver().query(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            new String[]{MediaStore.Images.Media.DATA},
                            null, null, MediaStore.Images.Media.DATE_ADDED + " DESC");
                    if (cur != null) {
                        while (cur.moveToNext()) {
                            String p = cur.getString(0);
                            if (p != null) list.add(p);
                        }
                        cur.close();
                    }
                } catch (Exception ignored) {}
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        paths = list;
                        loaded = true;
                        page = 0; row = 0; col = 0;
                        invalidate();
                    }
                });
            }
        }).start();
    }

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        if (event.getRepeatCount() > 0 && keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) return true;

        if (full) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (zoomLevel > 1.0f) { panX -= getWidth() / 4; clampPan(); invalidate(); }
                    else if (fullIdx > 0) showFull(fullIdx - 1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (zoomLevel > 1.0f) { panX += getWidth() / 4; clampPan(); invalidate(); }
                    else if (fullIdx < paths.size() - 1) showFull(fullIdx + 1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (zoomLevel > 1.0f) { panY -= getHeight() / 4; clampPan(); invalidate(); }
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (zoomLevel > 1.0f) { panY += getHeight() / 4; clampPan(); invalidate(); }
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    // Toggle between fit (1.0) and 2x zoom
                    if (zoomLevel > 1.0f) {
                        zoomLevel = 1.0f;
                        panX = 0; panY = 0;
                    } else {
                        zoomLevel = 2.0f;
                    }
                    clampPan();
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_STAR:
                    // Zoom in 5%
                    zoomLevel = Math.min(8.0f, zoomLevel * 1.05f);
                    clampPan();
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_POUND:
                    // Zoom out 5%
                    zoomLevel = zoomLevel / 1.05f;
                    if (zoomLevel <= 1.0f) {
                        zoomLevel = 1.0f;
                        panX = 0; panY = 0;
                    }
                    clampPan();
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_MENU:
                    full = false;
                    fullBmp = null;
                    zoomLevel = 1.0f;
                    invalidate();
                    return true;
            }
            return true;
        }

        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (col > 0) col--;
                else if (page > 0) { page--; col = COLS - 1; }
                invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (col < COLS - 1) col++;
                else if (page < pageCount() - 1) { page++; col = 0; }
                invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (row > 0) row--;
                else if (page > 0) { page--; row = ROWS - 1; }
                invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (row < ROWS - 1) row++;
                else if (page < pageCount() - 1) { page++; row = 0; }
                invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                int idx = focusIndex();
                if (idx >= 0 && idx < paths.size()) showFull(idx);
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_MENU:
                if (onClose != null) onClose.run();
                return true;
        }
        return true;
    }

    private int focusIndex() { return page * (COLS * ROWS) + row * COLS + col; }
    private int pageCount() { return Math.max(1, (paths.size() + COLS * ROWS - 1) / (COLS * ROWS)); }

    private void showFull(int idx) {
        fullIdx = idx;
        full = true;
        fullBmp = null;
        zoomLevel = 1.0f;
        panX = 0; panY = 0;
        loading = true;
        final String path = paths.get(idx);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap b = decode(path, 1280, 1280);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (full && fullIdx >= 0 && fullIdx < paths.size() && paths.get(fullIdx).equals(path)) {
                            fullBmp = b;
                            loading = false;
                            invalidate();
                        }
                    }
                });
            }
        }).start();
        invalidate();
    }

    private void clampPan() {
        if (fullBmp == null) { panX = 0; panY = 0; return; }
        int scaledW = (int) (fullBmp.getWidth() * zoomLevel);
        int scaledH = (int) (fullBmp.getHeight() * zoomLevel);
        int maxX = Math.max(0, scaledW - getWidth());
        int maxY = Math.max(0, scaledH - getHeight());
        panX = Math.max(0, Math.min(maxX, panX));
        panY = Math.max(0, Math.min(maxY, panY));
    }

    private static Bitmap decode(String path, int maxW, int maxH) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= maxW && o.outHeight / (sample * 2) >= maxH) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeFile(path, o2);
        } catch (Exception e) { return null; }
    }

    private void requestThumbs(int first) {
        for (int i = first; i < first + COLS * ROWS && i < paths.size(); i++) {
            final String path = paths.get(i);
            if (thumbs.get(path) != null) continue;
            thumbs.put(path, Bitmap.createBitmap(THUMB, THUMB, Bitmap.Config.ARGB_8888));
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Bitmap b = decode(path, THUMB, THUMB);
                    if (b != null) b = Bitmap.createScaledBitmap(b, THUMB, THUMB, true);
                    final Bitmap fb = (b != null) ? b : brokenThumb();
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            thumbs.put(path, fb);
                            invalidate();
                        }
                    });
                }
            }).start();
        }
    }

    private static Bitmap brokenThumb;
    private static Bitmap brokenThumb() {
        if (brokenThumb == null) {
            Bitmap b = Bitmap.createBitmap(THUMB, THUMB, Bitmap.Config.ARGB_8888);
            b.eraseColor(0xFF1A1A1A);
            Canvas c = new Canvas(b);
            Paint p = Ui.text(12, Ui.DIM, null);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText("?", THUMB / 2f, THUMB / 2f + 5, p);
            brokenThumb = b;
        }
        return brokenThumb;
    }

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);

        if (full) {
            drawFull(c, W, H);
            return;
        }

        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("PHOTOS", W / 2f, 20, th);
        Ui.dottedLine(c, 6, 28, W - 6, 28, Ui.DIM);

        if (paths.isEmpty()) {
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText(loaded ? "NO PICTURES" : "LOADING...", W / 2f, 160, d);
            Ui.softkeyBar(c, W, H, "", "");
            return;
        }

        int first = page * COLS * ROWS;
        requestThumbs(first);

        for (int r = 1; r < ROWS; r++)
            Ui.dottedLine(c, 0, GRID_TOP + r * CELL_H, W, GRID_TOP + r * CELL_H, Ui.DIM);
        for (int cc = 1; cc < COLS; cc++)
            Ui.dottedLine(c, cc * CELL_W, GRID_TOP, cc * CELL_W, GRID_TOP + ROWS * CELL_H, Ui.DIM);

        for (int r = 0; r < ROWS; r++) {
            for (int cc = 0; cc < COLS; cc++) {
                int idx = first + r * COLS + cc;
                if (idx >= paths.size()) continue;
                float x0 = cc * CELL_W;
                float y0 = GRID_TOP + r * CELL_H;
                Bitmap b = thumbs.get(paths.get(idx));
                if (b != null) {
                    c.drawBitmap(b, x0 + (CELL_W - THUMB) / 2f, y0 + (CELL_H - THUMB) / 2f, null);
                }
                if (idx == focusIndex()) {
                    Ui.dottedRect(c, new android.graphics.RectF(x0 + 2, y0 + 2, x0 + CELL_W - 2, y0 + CELL_H - 2), Ui.RED);
                }
            }
        }
        Ui.softkeyBar(c, W, H, "", "");
    }

    private void drawFull(Canvas c, int W, int H) {
        if (fullBmp != null) {
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            
            if (zoomLevel > 1.0f) {
                // Zoomed mode: map screen window back to bitmap coords
                float inv = 1.0f / zoomLevel;
                int sx = Math.max(0, Math.min((int) (panX * inv), fullBmp.getWidth() - 1));
                int sy = Math.max(0, Math.min((int) (panY * inv), fullBmp.getHeight() - 1));
                int ex = Math.max(sx + 1, Math.min((int) ((panX + W) * inv), fullBmp.getWidth()));
                int ey = Math.max(sy + 1, Math.min((int) ((panY + H) * inv), fullBmp.getHeight()));
                c.drawBitmap(fullBmp, new Rect(sx, sy, ex, ey), new Rect(0, 0, W, H), p);
            } else {
                // Fit mode: actually scale the bitmap to fit the screen
                float scale = Math.min(W / (float) fullBmp.getWidth(), H / (float) fullBmp.getHeight());
                int w = Math.round(fullBmp.getWidth() * scale);
                int h = Math.round(fullBmp.getHeight() * scale);
                int left = (W - w) / 2;
                int top = (H - h) / 2;
                c.drawBitmap(fullBmp, null, new Rect(left, top, left + w, top + h), p);
            }
        } else if (loading) {
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText("LOADING...", W / 2f, H / 2f, d);
        } else {
            Paint d = Ui.text(12, Ui.RED, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText("CANT OPEN", W / 2f, H / 2f, d);
        }

        Paint cnt = Ui.text(10, Ui.DIM, null);
        cnt.setTextAlign(Paint.Align.LEFT);
        String info = (fullIdx + 1) + "/" + paths.size();
        if (zoomLevel > 1.0f) {
            info += "  " + Math.round(zoomLevel * 100) + "%  *=in #=out";
        } else {
            info += "  center=zoom *=in #=out";
        }
        c.drawText(info, 6, H - 10, cnt);
    }
}