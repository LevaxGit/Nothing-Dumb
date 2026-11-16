package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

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

    private static int wallpaper = 0;
    private static Bitmap bgCache;

    /** 0 = black, 1 = dark gray, 2 = dot grid. */
    public static void setWallpaper(int id) {
        wallpaper = id;
        bgCache = null;
    }

    /** Cached full-screen background for the chosen wallpaper. */
    public static Bitmap background(int w, int h) {
        if (bgCache != null && bgCache.getWidth() == w && bgCache.getHeight() == h) {
            return bgCache;
        }
        Bitmap b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas bc = new Canvas(b);
        if (wallpaper == 1) {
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
