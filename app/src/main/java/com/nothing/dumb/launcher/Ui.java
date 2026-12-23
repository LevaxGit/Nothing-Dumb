package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.ExifInterface;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Shared design constants + drawing helpers for the Nothing-dumbphone look.
 * Everything is drawn in raw pixels: this device has one fixed 240x320 screen.
 */
public final class Ui {

    public static final int BG = 0xFF000000;
    public static final int FG = 0xFFFFFFFF;
    public static final int DIM = 0xFF8C8C8C;
    public static final int RED = 0xFFFF3B30;

    /** NDot 47 dot-matrix typeface (bundled in assets/fonts). */
    public static Typeface NDOT;

    private static final DashPathEffect DOTS = new DashPathEffect(new float[]{0.5f, 5f}, 0);

    // ---- wallpaper ---------------------------------------------------------

    private static final String CUSTOM_FILE = "custom_wallpaper_src.png";
    private static final String LEGACY_CUSTOM_FILE = "custom_wallpaper.png";
    private static int wallpaper = 0;
    private static Bitmap customBmp;
    private static Bitmap bgCache;

    /** 0 = black, 1 = dark gray, 2 = dot grid, 3 = custom image. */
    public static void setWallpaper(int id) {
        wallpaper = id;
        bgCache = null;
    }

    private static File customFile(Context c) {
        return new File(c.getFilesDir(), CUSTOM_FILE);
    }

    private static File legacyCustomFile(Context c) {
        return new File(c.getFilesDir(), LEGACY_CUSTOM_FILE);
    }

    public static boolean hasCustomWallpaper(Context c) {
        File f = customFile(c);
        if (f.exists() && f.length() > 0) return true;
        File old = legacyCustomFile(c);
        return old.exists() && old.length() > 0;
    }

    /** Loads the saved custom wallpaper and applies the current style. */
    public static void loadCustomWallpaper(Context c) {
        customBmp = null;
        bgCache = null;
        File f = customFile(c);
        if (!f.exists()) f = legacyCustomFile(c);
        if (!f.exists()) return;
        Bitmap src;
        try {
            src = BitmapFactory.decodeFile(f.getAbsolutePath());
        } catch (Exception e) {
            return;
        }
        if (src == null) return;
        int style = SettingsStore.wallpaperStyle(c);
        if (style == 0) {
            customBmp = src;
        } else {
            customBmp = glyphize(src, src.getWidth(), src.getHeight(), style);
            src.recycle();
        }
    }

    public static void deleteCustomWallpaper(Context c) {
        customBmp = null;
        bgCache = null;
        File f = customFile(c);
        if (f.exists()) f.delete();
        File old = legacyCustomFile(c);
        if (old.exists()) old.delete();
    }

    /**
     * Decodes a picked image, applies EXIF rotation, center-crops it to the
     * screen size and saves it as the custom wallpaper file.
     */
    public static boolean saveCustomWallpaper(Context c, Uri uri) {
        try {
            int tw = Math.max(1, c.getResources().getDisplayMetrics().widthPixels);
            int th = Math.max(1, c.getResources().getDisplayMetrics().heightPixels);

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                if (in == null) return false;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;

            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= tw
                    && bounds.outHeight / (sample * 2) >= th) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap b;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                if (in == null) return false;
                b = BitmapFactory.decodeStream(in, null, opts);
            }
            if (b == null) return false;

            // Apply EXIF orientation (phone photos are usually rotated 90°).
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    ExifInterface exif = new ExifInterface(in);
                    int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL);
                    Matrix m = new Matrix();
                    if (o == ExifInterface.ORIENTATION_ROTATE_90) m.postRotate(90);
                    else if (o == ExifInterface.ORIENTATION_ROTATE_180) m.postRotate(180);
                    else if (o == ExifInterface.ORIENTATION_ROTATE_270) m.postRotate(270);
                    else if (o == ExifInterface.ORIENTATION_FLIP_HORIZONTAL) m.postScale(-1, 1);
                    else if (o == ExifInterface.ORIENTATION_FLIP_VERTICAL) m.postScale(1, -1);
                    if (!m.isIdentity()) {
                        Bitmap rotated = Bitmap.createBitmap(b, 0, 0,
                                b.getWidth(), b.getHeight(), m, true);
                        if (rotated != b) b.recycle();
                        b = rotated;
                    }
                }
            } catch (Exception ignored) {
            }

            Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            canvas.drawColor(BG);
            float scale = Math.max(tw / (float) b.getWidth(), th / (float) b.getHeight());
            float dw = b.getWidth() * scale;
            float dh = b.getHeight() * scale;
            float left = (tw - dw) / 2f;
            float top = (th - dh) / 2f;
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(b, null, new RectF(left, top, left + dw, top + dh), p);
            b.recycle();

            File dir = c.getFilesDir();
            File tmp = new File(dir, CUSTOM_FILE + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                if (!out.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                    out.recycle();
                    tmp.delete();
                    return false;
                }
            }
            out.recycle();
            File dst = customFile(c);
            if (dst.exists()) dst.delete();
            if (!tmp.renameTo(dst)) {
                tmp.delete();
                return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Converts an image into dots on a background: each grid cell gets a dot
     * whose radius tracks the cell's (auto-contrasted) brightness.
     * Styles: 1 = fine, 2 = medium, 3 = bold, 4 = red, 5 = inverted,
     * 6 = matrix (white with red highlights).
     */
    private static Bitmap glyphize(Bitmap src, int w, int h, int style) {
        final int cell;
        final float maxRadius;
        final float gamma;
        if (style == 1) {
            cell = 4; maxRadius = 1.55f; gamma = 0.9f;
        } else if (style == 3) {
            cell = 10; maxRadius = 4.0f; gamma = 0.8f;
        } else {
            cell = 6; maxRadius = 2.35f; gamma = 0.85f;
        }
        final boolean matrix = style == 6;
        final int dotColor;
        final int bgColor;
        if (style == 5) {
            dotColor = BG;
            bgColor = FG;
        } else if (style == 4) {
            dotColor = RED;
            bgColor = BG;
        } else {
            dotColor = FG;
            bgColor = BG;
        }
        int cols = Math.max(1, w / cell);
        int rows = Math.max(1, h / cell);
        Bitmap small = Bitmap.createScaledBitmap(src, cols, rows, true);
        float[] lum = new float[cols * rows];
        float min = 1f, max = 0f;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                int px = small.getPixel(x, y);
                float r = ((px >> 16) & 0xFF) / 255f;
                float g = ((px >> 8) & 0xFF) / 255f;
                float b = (px & 0xFF) / 255f;
                float l = 0.299f * r + 0.587f * g + 0.114f * b;
                lum[y * cols + x] = l;
                if (l < min) min = l;
                if (l > max) max = l;
            }
        }
        if (small != src) small.recycle();

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(bgColor);
        Paint p = fill(dotColor);
        Paint red = matrix ? fill(RED) : p;
        float range = max - min;
        float offX = (w - cols * cell) / 2f;
        float offY = (h - rows * cell) / 2f;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                float raw = (lum[y * cols + x] - min) / (range > 0.04f ? range : 1f);
                float l = (float) Math.pow(raw, gamma);
                if (l < 0.06f) continue;
                float cx = offX + x * cell + cell / 2f;
                float cy = offY + y * cell + cell / 2f;
                c.drawCircle(cx, cy, maxRadius * l,
                        (matrix && raw >= 0.82f) ? red : p);
            }
        }
        return out;
    }

    /** Cached full-screen background for the chosen wallpaper. */
    public static Bitmap background(int w, int h) {
        if (bgCache != null && bgCache.getWidth() == w && bgCache.getHeight() == h) {
            return bgCache;
        }
        Bitmap b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas bc = new Canvas(b);
        if (wallpaper == 3 && customBmp != null) {
            bc.drawColor(BG);
            float scale = Math.max(w / (float) customBmp.getWidth(),
                    h / (float) customBmp.getHeight());
            float dw = customBmp.getWidth() * scale;
            float dh = customBmp.getHeight() * scale;
            float left = (w - dw) / 2f;
            float top = (h - dh) / 2f;
            bc.drawBitmap(customBmp, null, new RectF(left, top, left + dw, top + dh),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
        } else if (wallpaper == 1) {
            bc.drawColor(0xFF141414);
        } else {
            bc.drawColor(BG);
            if (wallpaper == 2) {
                Paint p = fill(0xFF1E1E1E);
                for (int y = 6; y < h; y += 10) {
                    for (int x = 6; x < w; x += 10) {
                        bc.drawCircle(x, y, 1.2f, p);
                    }
                }
            }
        }
        bgCache = b;
        return b;
    }

    private Ui() {
    }

    public static void init(Context c) {
        if (NDOT == null) {
            NDOT = Typeface.createFromAsset(c.getAssets(), "fonts/ndot47.otf");
        }
    }

    public static Paint fill(int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        return p;
    }

    public static Paint text(float sizePx, int color, Typeface tf) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setTextSize(sizePx);
        p.setTypeface(tf);
        return p;
    }

    /** Horizontal/vertical dotted line, round-cap dots. */
    public static void dottedLine(Canvas c, float x1, float y1, float x2, float y2, int color) {
        Paint p = fill(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setPathEffect(DOTS);
        c.drawLine(x1, y1, x2, y2, p);
    }

    /** Dotted rounded-rectangle outline (focus ring / panel border). */
    public static void dottedRect(Canvas c, RectF r, int color) {
        Paint p = fill(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setPathEffect(DOTS);
        c.drawRoundRect(r, 6, 6, p);
    }

    /** Left-pointing chevron (right softkey "back" glyph). */
    public static void drawChevronLeft(Canvas c, float cx, float cy, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(cx + 3, cy - 5, cx - 3, cy, p);
        c.drawLine(cx - 3, cy, cx + 3, cy + 5, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** Hamburger glyph (left softkey "menu"). */
    public static void drawHamburger(Canvas c, float x, float y, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 3; i++) {
            c.drawLine(x, y + i * 3.5f, x + 9, y + i * 3.5f, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    /** Standard softkey bar: hamburger + center label + back chevron. */
    public static void softkeyBar(Canvas c, int w, int h,
            String center, String right) {
        dottedLine(c, 6, h - 26, w - 6, h - 26, DIM);
        drawHamburger(c, 7, h - 20, fill(FG));
        if (center != null && !center.isEmpty()) {
            Paint sk = text(10, FG, NDOT);
            sk.setTextAlign(Paint.Align.CENTER);
            c.drawText(center, w / 2f, h - 9, sk);
        }
        if (right != null && !right.isEmpty()) {
            Paint sk2 = text(10, FG, NDOT);
            sk2.setTextAlign(Paint.Align.RIGHT);
            c.drawText(right, w - 18, h - 9, sk2);
        }
        drawChevronLeft(c, w - 10, h - 13, fill(FG));
    }
}
